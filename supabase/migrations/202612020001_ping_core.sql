-- Ping messaging backend — Supabase Postgres
-- Apply this entire file once in Supabase SQL Editor as project owner.
-- The Android app uses only the public publishable key. Never put service_role in the APK.

create extension if not exists pgcrypto;

drop function if exists public.ping_is_blocked(uuid, uuid);

create table if not exists public.profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    username text not null unique check (username = lower(username) and username ~ '^[a-z0-9_]{3,24}$'),
    display_name text not null check (char_length(display_name) between 1 and 48),
    about text not null default 'Available on Ping' check (char_length(about) <= 120),
    avatar_path text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.conversations (
    id uuid primary key default gen_random_uuid(),
    name text,
    is_group boolean not null default false,
    created_by uuid not null references public.profiles(id) on delete restrict,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    check ((is_group and name is not null and char_length(name) between 1 and 60) or (not is_group))
);

create table if not exists public.conversation_members (
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    role text not null default 'member' check (role in ('owner','member')),
    joined_at timestamptz not null default now(),
    last_read_at timestamptz not null default now(),
    primary key (conversation_id, user_id)
);

create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    sender_id uuid not null references public.profiles(id) on delete restrict,
    body text not null default '' check (char_length(body) <= 4000),
    message_type text not null default 'text' check (message_type in ('text','image')),
    attachment_path text,
    client_nonce uuid not null,
    created_at timestamptz not null default now(),
    edited_at timestamptz,
    deleted_at timestamptz,
    unique (sender_id, client_nonce),
    check ((message_type = 'text' and char_length(btrim(body)) > 0 and attachment_path is null)
        or (message_type = 'image' and attachment_path is not null))
);

create table if not exists public.typing_presence (
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    is_typing boolean not null default false,
    updated_at timestamptz not null default now(),
    primary key (conversation_id, user_id)
);

create table if not exists public.user_blocks (
    blocker_id uuid not null references public.profiles(id) on delete cascade,
    blocked_id uuid not null references public.profiles(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (blocker_id, blocked_id),
    check (blocker_id <> blocked_id)
);

-- Profile RPCs prevent the mobile client from enumerating the profiles table.
create or replace function public.ping_my_profile()
returns table (id uuid, username text, display_name text, avatar_path text, about text)
language sql
stable
security definer
set search_path = ''
as $$
    select p.id, p.username, p.display_name, p.avatar_path, p.about
    from public.profiles p
    where p.id = (select auth.uid())
    limit 1;
$$;

create or replace function public.ping_search_people(p_username text)
returns table (id uuid, username text, display_name text, avatar_path text, about text)
language sql
stable
security definer
set search_path = ''
as $$
    select p.id, p.username, p.display_name, p.avatar_path, p.about
    from public.profiles p
    where (select auth.uid()) is not null
      and p.id <> (select auth.uid())
      and p.username = lower(btrim(coalesce(p_username, '')))
    limit 1;
$$;

revoke all on function public.ping_my_profile() from public, anon;
revoke all on function public.ping_search_people(text) from public, anon;

create or replace function public.ping_conversation_has_blocked_pair(p_conversation_id uuid, p_sender_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
    select exists (
        select 1
        from public.conversation_members cm
        join public.user_blocks b on
            (b.blocker_id = p_sender_id and b.blocked_id = cm.user_id)
            or (b.blocked_id = p_sender_id and b.blocker_id = cm.user_id)
        where p_sender_id = (select auth.uid())
          and exists (
              select 1 from public.conversation_members mine
              where mine.conversation_id = p_conversation_id and mine.user_id = (select auth.uid())
          )
          and cm.conversation_id = p_conversation_id and cm.user_id <> p_sender_id
    );
$$;
revoke all on function public.ping_conversation_has_blocked_pair(uuid, uuid) from public;
grant execute on function public.ping_conversation_has_blocked_pair(uuid, uuid) to authenticated;

create index if not exists messages_conversation_created_idx on public.messages (conversation_id, created_at desc);
create index if not exists conversation_members_user_idx on public.conversation_members (user_id, joined_at desc);
create index if not exists typing_presence_updated_idx on public.typing_presence (conversation_id, updated_at desc);

-- Create a private profile when an email account is created. Metadata is validated by table constraints.
create or replace function public.ping_handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_username text;
    v_display text;
begin
    v_username := lower(coalesce(new.raw_user_meta_data->>'username', 'ping_' || replace(left(new.id::text, 8), '-', '')));
    v_display := coalesce(nullif(btrim(new.raw_user_meta_data->>'display_name'), ''), v_username);
    if v_username !~ '^[a-z0-9_]{3,24}$' then
        v_username := 'ping_' || replace(left(new.id::text, 8), '-', '');
    end if;
    insert into public.profiles(id, username, display_name)
    values (new.id, v_username, left(v_display, 48))
    on conflict (id) do nothing;
    return new;
end;
$$;

drop trigger if exists ping_on_auth_user_created on auth.users;
create trigger ping_on_auth_user_created
    after insert on auth.users
    for each row execute procedure public.ping_handle_new_user();

create or replace function public.ping_touch_profile()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    new.updated_at := now();
    return new;
end;
$$;
drop trigger if exists ping_profile_touch_updated_at on public.profiles;
create trigger ping_profile_touch_updated_at
    before update on public.profiles
    for each row execute procedure public.ping_touch_profile();

alter table public.profiles enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.typing_presence enable row level security;
alter table public.user_blocks enable row level security;

drop policy if exists "Ping profiles visible to signed-in users" on public.profiles;
drop policy if exists "Users read their own profile" on public.profiles;
create policy "Users read their own profile" on public.profiles
    for select to authenticated using (id = (select auth.uid()));
drop policy if exists "Users create their own profile" on public.profiles;
create policy "Users create their own profile" on public.profiles
    for insert to authenticated with check (id = (select auth.uid()));
drop policy if exists "Users update their own profile" on public.profiles;
create policy "Users update their own profile" on public.profiles
    for update to authenticated using (id = (select auth.uid())) with check (id = (select auth.uid()));

drop policy if exists "Members read conversations" on public.conversations;
create policy "Members read conversations" on public.conversations
    for select to authenticated using (
        exists (select 1 from public.conversation_members cm
                where cm.conversation_id = conversations.id and cm.user_id = (select auth.uid()))
    );

drop policy if exists "Users read their memberships" on public.conversation_members;
create policy "Users read their memberships" on public.conversation_members
    for select to authenticated using (user_id = (select auth.uid()));
drop policy if exists "Users update their own read marker" on public.conversation_members;
create policy "Users update their own read marker" on public.conversation_members
    for update to authenticated using (user_id = (select auth.uid()))
    with check (user_id = (select auth.uid()));

drop policy if exists "Conversation members read messages" on public.messages;
create policy "Conversation members read messages" on public.messages
    for select to authenticated using (
        exists (select 1 from public.conversation_members cm
                where cm.conversation_id = messages.conversation_id and cm.user_id = (select auth.uid()))
    );
drop policy if exists "Members send their own messages" on public.messages;
create policy "Members send their own messages" on public.messages
    for insert to authenticated with check (
        sender_id = (select auth.uid())
        and exists (select 1 from public.conversation_members cm
                    where cm.conversation_id = messages.conversation_id and cm.user_id = (select auth.uid()))
        and not public.ping_conversation_has_blocked_pair(messages.conversation_id, (select auth.uid()))
    );
drop policy if exists "Senders edit their own messages" on public.messages;
create policy "Senders delete their own messages" on public.messages
    for update to authenticated using (
        sender_id = (select auth.uid()) and deleted_at is null
    ) with check (
        sender_id = (select auth.uid()) and deleted_at is not null
    );

drop policy if exists "Members read typing presence" on public.typing_presence;
create policy "Members read typing presence" on public.typing_presence
    for select to authenticated using (
        exists (select 1 from public.conversation_members cm
                where cm.conversation_id = typing_presence.conversation_id and cm.user_id = (select auth.uid()))
    );
drop policy if exists "Members update their typing presence" on public.typing_presence;
drop policy if exists "Members refresh their typing presence" on public.typing_presence;

drop policy if exists "Users manage their own blocks" on public.user_blocks;
create policy "Users manage their own blocks" on public.user_blocks
    for all to authenticated using (blocker_id = (select auth.uid()))
    with check (blocker_id = (select auth.uid()));

-- The app can set only the current user's typing flag for a conversation they belong to.
create or replace function public.ping_set_typing(p_conversation_id uuid, p_is_typing boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_me uuid := auth.uid();
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if not exists (
        select 1 from public.conversation_members cm
        where cm.conversation_id = p_conversation_id and cm.user_id = v_me
    ) then raise exception 'You are not a member of this conversation'; end if;
    insert into public.typing_presence(conversation_id, user_id, is_typing, updated_at)
    values (p_conversation_id, v_me, p_is_typing, now())
    on conflict (conversation_id, user_id) do update
        set is_typing = excluded.is_typing, updated_at = excluded.updated_at;
end;
$$;
revoke all on function public.ping_set_typing(uuid, boolean) from public, anon;
grant execute on function public.ping_set_typing(uuid, boolean) to authenticated;

-- Direct chats are idempotent: a repeated tap opens the existing one-to-one conversation.
create or replace function public.create_direct_conversation(p_other_user_id uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_me uuid := auth.uid();
    v_conversation_id uuid;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if p_other_user_id is null or p_other_user_id = v_me then raise exception 'Choose another Ping user'; end if;
    if not exists (select 1 from public.profiles p where p.id = p_other_user_id) then raise exception 'Ping user not found'; end if;
    if exists (select 1 from public.user_blocks b where
        (b.blocker_id = v_me and b.blocked_id = p_other_user_id)
        or (b.blocker_id = p_other_user_id and b.blocked_id = v_me)) then
        raise exception 'This conversation cannot be started because one account has blocked the other';
    end if;

    -- Serialize concurrent starts for the same user pair to avoid duplicate direct chats.
    perform pg_advisory_xact_lock(hashtextextended(
        least(v_me::text, p_other_user_id::text) || ':' || greatest(v_me::text, p_other_user_id::text), 0
    ));

    select c.id into v_conversation_id
    from public.conversations c
    where c.is_group = false
      and exists (select 1 from public.conversation_members a where a.conversation_id = c.id and a.user_id = v_me)
      and exists (select 1 from public.conversation_members b where b.conversation_id = c.id and b.user_id = p_other_user_id)
      and (select count(*) from public.conversation_members n where n.conversation_id = c.id) = 2
    limit 1;

    if v_conversation_id is null then
        insert into public.conversations(created_by, is_group) values (v_me, false) returning id into v_conversation_id;
        insert into public.conversation_members(conversation_id, user_id, role)
        values (v_conversation_id, v_me, 'owner'), (v_conversation_id, p_other_user_id, 'member');
    end if;
    return v_conversation_id;
end;
$$;

create or replace function public.create_group_conversation(p_name text, p_member_ids uuid[])
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_me uuid := auth.uid();
    v_id uuid;
    v_member uuid;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if char_length(btrim(coalesce(p_name,''))) not between 1 and 60 then raise exception 'Group name must be 1 to 60 characters'; end if;
    if coalesce(array_length(p_member_ids, 1), 0) < 1 or array_length(p_member_ids, 1) > 49 then
        raise exception 'Choose between 1 and 49 other people';
    end if;
    if (select count(distinct member_id) from unnest(p_member_ids) as ids(member_id)
        where member_id <> v_me and exists (select 1 from public.profiles p where p.id = member_id)) < 1 then
        raise exception 'Choose at least one other Ping user';
    end if;
    insert into public.conversations(name, is_group, created_by)
    values (btrim(p_name), true, v_me) returning id into v_id;
    insert into public.conversation_members(conversation_id, user_id, role) values (v_id, v_me, 'owner');
    foreach v_member in array p_member_ids loop
        if v_member <> v_me and exists(select 1 from public.profiles p where p.id = v_member) then
            if exists(select 1 from public.user_blocks b where
                (b.blocker_id = v_me and b.blocked_id = v_member)
                or (b.blocker_id = v_member and b.blocked_id = v_me)) then
                raise exception 'A selected person cannot be added to this group';
            end if;
            insert into public.conversation_members(conversation_id, user_id, role)
            values (v_id, v_member, 'member') on conflict do nothing;
        end if;
    end loop;
    return v_id;
end;
$$;

create or replace function public.list_my_conversations()
returns table (
    conversation_id uuid,
    name text,
    is_group boolean,
    updated_at timestamptz,
    last_message text,
    last_message_at timestamptz,
    member_count integer,
    other_user_id uuid,
    other_username text,
    unread_count integer
)
language sql
stable
security definer
set search_path = ''
as $$
    select c.id,
        case when c.is_group then c.name else coalesce(p.display_name, p.username, 'Ping chat') end,
        c.is_group,
        c.updated_at,
        case when lm.deleted_at is not null then 'Message deleted'
             when lm.message_type = 'image' then 'Photo'
             else coalesce(lm.body, '') end,
        lm.created_at,
        coalesce(mc.member_count, 1)::integer,
        p.id,
        p.username,
        coalesce(unread.count_unread, 0)::integer
    from public.conversation_members mine
    join public.conversations c on c.id = mine.conversation_id
    left join lateral (
        select m.body, m.message_type, m.created_at, m.deleted_at
        from public.messages m where m.conversation_id = c.id
        order by m.created_at desc limit 1
    ) lm on true
    left join lateral (
        select cm.user_id from public.conversation_members cm
        where cm.conversation_id = c.id and cm.user_id <> auth.uid()
        order by cm.joined_at limit 1
    ) other_member on true
    left join public.profiles p on p.id = other_member.user_id
    left join lateral (
        select count(*)::integer as member_count from public.conversation_members cm
        where cm.conversation_id = c.id
    ) mc on true
    left join lateral (
        select count(*)::integer as count_unread from public.messages m
        where m.conversation_id = c.id and m.sender_id <> auth.uid() and m.created_at > mine.last_read_at
    ) unread on true
    where mine.user_id = auth.uid()
    order by coalesce(lm.created_at, c.updated_at) desc;
$$;

-- Keep conversation order current after a message arrives.
create or replace function public.ping_touch_conversation()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    update public.conversations set updated_at = new.created_at where id = new.conversation_id;
    return new;
end;
$$;
drop trigger if exists ping_message_touch_conversation on public.messages;
create trigger ping_message_touch_conversation after insert on public.messages
for each row execute procedure public.ping_touch_conversation();

-- Supabase Realtime: subscribe only on member-authorized private topics.
drop policy if exists "Ping conversation members receive realtime" on realtime.messages;
create policy "Ping conversation members receive realtime" on realtime.messages
    for select to authenticated using (
        exists (select 1 from public.conversation_members cm
                where cm.user_id = (select auth.uid())
                  and realtime.topic() = 'conversation:' || cm.conversation_id::text)
    );
drop policy if exists "Ping conversation members send realtime" on realtime.messages;
create policy "Ping conversation members send realtime" on realtime.messages
    for insert to authenticated with check (
        exists (select 1 from public.conversation_members cm
                where cm.user_id = (select auth.uid())
                  and realtime.topic() = 'conversation:' || cm.conversation_id::text)
    );

do $$ begin
    alter publication supabase_realtime add table public.messages;
exception when duplicate_object then null;
end $$;

-- Private image bucket. Each object path starts with its conversation UUID.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('ping-media', 'ping-media', false, 12582912, array['image/jpeg','image/png','image/webp'])
on conflict (id) do update set public = false, file_size_limit = 12582912,
    allowed_mime_types = array['image/jpeg','image/png','image/webp'];

drop policy if exists "Ping members upload conversation images" on storage.objects;
create policy "Ping members upload conversation images" on storage.objects
    for insert to authenticated with check (
        bucket_id = 'ping-media' and exists (
            select 1 from public.conversation_members cm
            where cm.user_id = (select auth.uid())
              and cm.conversation_id::text = (storage.foldername(name))[1]
        )
    );
drop policy if exists "Ping members view conversation images" on storage.objects;
create policy "Ping members view conversation images" on storage.objects
    for select to authenticated using (
        bucket_id = 'ping-media' and exists (
            select 1 from public.conversation_members cm
            where cm.user_id = (select auth.uid())
              and cm.conversation_id::text = (storage.foldername(name))[1]
        )
    );

-- Keep client-side writes column-scoped. The mobile client cannot rewrite membership,
-- message ownership, conversation IDs, attachment paths, or account identifiers.
revoke all on public.profiles from anon, authenticated;
revoke all on public.conversations from anon, authenticated;
revoke all on public.conversation_members from anon, authenticated;
revoke all on public.messages from anon, authenticated;
revoke all on public.typing_presence from anon, authenticated;
revoke all on public.user_blocks from anon, authenticated;

grant select (id) on public.profiles to authenticated;
grant update (display_name, about) on public.profiles to authenticated;
grant select on public.conversations to authenticated;
grant select on public.conversation_members to authenticated;
grant update (last_read_at) on public.conversation_members to authenticated;
grant select on public.messages to authenticated;
grant insert (conversation_id, sender_id, body, message_type, attachment_path, client_nonce)
    on public.messages to authenticated;
grant update (deleted_at) on public.messages to authenticated;
grant select on public.typing_presence to authenticated;
grant select, delete on public.user_blocks to authenticated;
grant insert (blocker_id, blocked_id) on public.user_blocks to authenticated;

revoke all on function public.ping_set_typing(uuid, boolean) from public, anon;
revoke all on function public.ping_my_profile() from public, anon;
revoke all on function public.ping_search_people(text) from public, anon;
revoke all on function public.ping_conversation_has_blocked_pair(uuid, uuid) from public, anon;
revoke all on function public.create_direct_conversation(uuid) from public, anon;
revoke all on function public.create_group_conversation(text, uuid[]) from public, anon;
revoke all on function public.list_my_conversations() from public, anon;
grant execute on function public.ping_set_typing(uuid, boolean) to authenticated;
grant execute on function public.ping_my_profile() to authenticated;
grant execute on function public.ping_search_people(text) to authenticated;
grant execute on function public.ping_conversation_has_blocked_pair(uuid, uuid) to authenticated;
grant execute on function public.create_direct_conversation(uuid) to authenticated;
grant execute on function public.create_group_conversation(text, uuid[]) to authenticated;
grant execute on function public.list_my_conversations() to authenticated;
