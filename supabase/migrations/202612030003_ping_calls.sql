-- Ping 2.2 calling sessions. Media is routed by LiveKit; Supabase stores only call state.
-- Apply after 202612030002_ping_account_groups.sql. Never reset the project.

create table if not exists public.ping_calls (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    room_name text not null unique,
    initiated_by uuid references public.profiles(id) on delete set null,
    media_mode text not null check (media_mode in ('voice', 'video')),
    status text not null default 'ringing' check (status in ('ringing', 'active', 'ended', 'missed')),
    created_at timestamptz not null default now(),
    expires_at timestamptz,
    accepted_at timestamptz,
    ended_at timestamptz
);

create table if not exists public.ping_call_participants (
    call_id uuid not null references public.ping_calls(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    response text not null default 'ringing' check (response in ('ringing', 'accepted', 'declined', 'left')),
    responded_at timestamptz,
    primary key (call_id, user_id)
);

create index if not exists ping_calls_conversation_created_idx
    on public.ping_calls (conversation_id, created_at desc);
create index if not exists ping_call_participants_user_idx
    on public.ping_call_participants (user_id, call_id);

alter table public.ping_calls enable row level security;
alter table public.ping_call_participants enable row level security;

drop policy if exists "Ping participants read their call state" on public.ping_calls;
create policy "Ping participants read their call state" on public.ping_calls
    for select to authenticated using (
        exists (
            select 1 from public.ping_call_participants p
            where p.call_id = ping_calls.id and p.user_id = (select auth.uid())
        )
    );

drop policy if exists "Ping users read their call participant state" on public.ping_call_participants;
create policy "Ping users read their call participant state" on public.ping_call_participants
    for select to authenticated using (user_id = (select auth.uid()));

revoke all on public.ping_calls from anon, authenticated;
revoke all on public.ping_call_participants from anon, authenticated;
grant select on public.ping_calls, public.ping_call_participants to authenticated;

create or replace function public.ping_start_call(p_conversation_id uuid, p_media_mode text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_user uuid := (select auth.uid());
    v_call_id uuid := gen_random_uuid();
    v_room_name text;
begin
    if v_user is null then raise exception 'Sign in to start a call'; end if;
    if p_media_mode not in ('voice', 'video') then raise exception 'Unsupported call mode'; end if;
    -- Serialize call starts per conversation to prevent two near-simultaneous calls.
    perform pg_advisory_xact_lock(hashtextextended(p_conversation_id::text, 0));
    if not exists (
        select 1 from public.conversation_members cm
        where cm.conversation_id = p_conversation_id and cm.user_id = v_user
    ) then raise exception 'You are not a member of this conversation'; end if;

    -- Preserve direct-chat blocking semantics for calls as well as messages.
    if exists (
        select 1
          from public.conversations c
         where c.id = p_conversation_id and not c.is_group
           and exists (
               select 1
                 from public.conversation_members other_member
                 join public.user_blocks b
                   on (b.blocker_id = v_user and b.blocked_id = other_member.user_id)
                   or (b.blocker_id = other_member.user_id and b.blocked_id = v_user)
                where other_member.conversation_id = p_conversation_id
                  and other_member.user_id <> v_user
           )
    ) then
        raise exception 'Calls are unavailable for this conversation';
    end if;

    update public.ping_calls c
       set status = 'missed', ended_at = now()
     where c.conversation_id = p_conversation_id
       and c.status = 'ringing' and c.expires_at <= now();

    if exists (
        select 1 from public.ping_calls c
        where c.conversation_id = p_conversation_id
          and (c.status = 'active' or (c.status = 'ringing' and c.expires_at > now()))
    ) then
        raise exception 'A call is already in progress in this chat';
    end if;

    v_room_name := 'ping-call-' || v_call_id::text;
    insert into public.ping_calls(id, conversation_id, room_name, initiated_by, media_mode, status, expires_at)
    values (v_call_id, p_conversation_id, v_room_name, v_user, p_media_mode, 'ringing', now() + interval '60 seconds');

    insert into public.ping_call_participants(call_id, user_id, response, responded_at)
    select v_call_id, cm.user_id,
           case when cm.user_id = v_user then 'accepted' else 'ringing' end,
           case when cm.user_id = v_user then now() else null end
      from public.conversation_members cm
     where cm.conversation_id = p_conversation_id;

    return jsonb_build_object('call_id', v_call_id, 'room_name', v_room_name,
                              'media_mode', p_media_mode, 'status', 'ringing', 'created_at', now());
end;
$$;

create or replace function public.ping_current_call(p_conversation_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
    select jsonb_build_object(
        'call_id', c.id,
        'conversation_id', c.conversation_id,
        'room_name', c.room_name,
        'initiated_by', c.initiated_by,
        'initiator_name', coalesce(pr.display_name, 'Ping user'),
        'media_mode', c.media_mode,
        'status', c.status,
        'my_response', mine.response,
        'created_at', c.created_at
    )
    from public.ping_calls c
    join public.ping_call_participants mine on mine.call_id = c.id and mine.user_id = (select auth.uid())
    left join public.profiles pr on pr.id = c.initiated_by
    where c.conversation_id = p_conversation_id
      and mine.response in ('ringing', 'accepted')
      and (c.status = 'active' or (c.status = 'ringing' and c.expires_at > now()))
    order by c.created_at desc
    limit 1;
$$;

create or replace function public.ping_get_call(p_call_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
    select jsonb_build_object(
        'call_id', c.id,
        'conversation_id', c.conversation_id,
        'room_name', c.room_name,
        'initiated_by', c.initiated_by,
        'initiator_name', coalesce(pr.display_name, 'Ping user'),
        'media_mode', c.media_mode,
        'status', c.status,
        'my_response', mine.response,
        'created_at', c.created_at
    )
    from public.ping_calls c
    join public.ping_call_participants mine on mine.call_id = c.id and mine.user_id = (select auth.uid())
    left join public.profiles pr on pr.id = c.initiated_by
    where c.id = p_call_id
    limit 1;
$$;

create or replace function public.ping_respond_call(p_call_id uuid, p_accept boolean)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_user uuid := (select auth.uid());
    v_call public.ping_calls%rowtype;
    v_response text;
begin
    if v_user is null then raise exception 'Sign in to answer a call'; end if;
    select * into v_call from public.ping_calls where id = p_call_id for update;
    if not found then raise exception 'Call not found'; end if;
    if v_call.status not in ('ringing', 'active')
       or (v_call.status = 'ringing' and v_call.expires_at <= now()) then
        raise exception 'This call has expired';
    end if;
    select p.response into v_response
      from public.ping_call_participants p
     where p.call_id = p_call_id and p.user_id = v_user;
    if not found then raise exception 'You were not invited to this call'; end if;
    if v_response = 'accepted' and p_accept then
        return public.ping_get_call(p_call_id);
    end if;
    if v_response <> 'ringing' then raise exception 'This invitation is no longer active'; end if;

    update public.ping_call_participants
       set response = case when p_accept then 'accepted' else 'declined' end,
           responded_at = now()
     where call_id = p_call_id and user_id = v_user and response = 'ringing';

    if p_accept then
        update public.ping_calls set status = 'active', accepted_at = coalesce(accepted_at, now()), expires_at = null
         where id = p_call_id and status = 'ringing';
    elsif not exists (
        select 1 from public.ping_call_participants p
        where p.call_id = p_call_id and p.response = 'ringing'
    ) then
        update public.ping_calls set status = 'missed', ended_at = now() where id = p_call_id and status = 'ringing';
    end if;

    return public.ping_get_call(p_call_id);
end;
$$;

create or replace function public.ping_leave_call(p_call_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_user uuid := (select auth.uid());
    v_initiator uuid;
begin
    if v_user is null then raise exception 'Sign in to leave a call'; end if;
    select initiated_by into v_initiator from public.ping_calls where id = p_call_id for update;
    if not found then return; end if;
    if not exists (select 1 from public.ping_call_participants p where p.call_id = p_call_id and p.user_id = v_user) then
        raise exception 'You are not a participant in this call';
    end if;

    update public.ping_call_participants
       set response = 'left', responded_at = now()
     where call_id = p_call_id and user_id = v_user and response = 'accepted';

    if v_user = v_initiator then
        update public.ping_call_participants
           set response = 'left', responded_at = now()
         where call_id = p_call_id and user_id <> v_user and response in ('accepted', 'ringing');
        update public.ping_calls set status = 'ended', ended_at = now()
         where id = p_call_id and status in ('ringing', 'active');
    elsif not exists (
        select 1 from public.ping_call_participants p
        where p.call_id = p_call_id and p.response = 'accepted'
    ) then
        update public.ping_calls set status = 'ended', ended_at = now() where id = p_call_id and status in ('ringing', 'active');
    end if;
end;
$$;

revoke all on function public.ping_start_call(uuid, text) from public, anon;
revoke all on function public.ping_current_call(uuid) from public, anon;
revoke all on function public.ping_get_call(uuid) from public, anon;
revoke all on function public.ping_respond_call(uuid, boolean) from public, anon;
revoke all on function public.ping_leave_call(uuid) from public, anon;
grant execute on function public.ping_start_call(uuid, text) to authenticated;
grant execute on function public.ping_current_call(uuid) to authenticated;
grant execute on function public.ping_get_call(uuid) to authenticated;
grant execute on function public.ping_respond_call(uuid, boolean) to authenticated;
grant execute on function public.ping_leave_call(uuid) to authenticated;
