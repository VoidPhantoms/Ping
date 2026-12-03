-- Ping 2.0 feature migration. Apply AFTER 202612020001_ping_core.sql.
-- Safe to re-run. Does not drop existing user data or replace the existing schema.

-- 1) Rich message metadata and file types.
alter table public.messages add column if not exists reply_to_id uuid references public.messages(id) on delete set null;
alter table public.messages add column if not exists forwarded_from_id uuid references public.messages(id) on delete set null;
alter table public.messages add column if not exists attachment_name text;
alter table public.messages add column if not exists attachment_mime text;
alter table public.messages add column if not exists attachment_size bigint;
alter table public.messages add column if not exists pinned_at timestamptz;
alter table public.messages add column if not exists pinned_by uuid references public.profiles(id) on delete set null;

alter table public.messages drop constraint if exists messages_message_type_check;
alter table public.messages add constraint messages_message_type_check
    check (message_type in ('text', 'image', 'file', 'audio', 'video'));
alter table public.messages drop constraint if exists messages_check;
alter table public.messages drop constraint if exists messages_attachment_shape_check;
alter table public.messages add constraint messages_attachment_shape_check check (
    (message_type = 'text' and char_length(btrim(body)) between 1 and 4000 and attachment_path is null)
    or (message_type in ('image','file','audio','video') and attachment_path is not null
        and char_length(coalesce(attachment_name,'')) <= 180
        and coalesce(attachment_size,0) between 0 and 26214400)
);
create index if not exists messages_reply_to_idx on public.messages(reply_to_id) where reply_to_id is not null;
create index if not exists messages_pinned_idx on public.messages(conversation_id, pinned_at desc) where pinned_at is not null;

-- Reply targets must belong to the same conversation. This prevents cross-chat references.
create or replace function public.ping_validate_message_links()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    if new.reply_to_id is not null and not exists (
        select 1 from public.messages m where m.id = new.reply_to_id and m.conversation_id = new.conversation_id
    ) then raise exception 'Reply target must belong to the same conversation'; end if;
    if new.forwarded_from_id is not null and not exists (
        select 1 from public.messages m where m.id = new.forwarded_from_id
    ) then raise exception 'Forwarded message does not exist'; end if;
    return new;
end;
$$;
drop trigger if exists ping_validate_message_links_trigger on public.messages;
create trigger ping_validate_message_links_trigger before insert or update of reply_to_id, forwarded_from_id
on public.messages for each row execute procedure public.ping_validate_message_links();

create or replace function public.ping_mark_message_edited()
returns trigger language plpgsql set search_path = '' as $$
begin
    if new.body is distinct from old.body then new.edited_at := now(); end if;
    return new;
end;
$$;
drop trigger if exists ping_mark_message_edited_trigger on public.messages;
create trigger ping_mark_message_edited_trigger before update of body on public.messages
for each row execute procedure public.ping_mark_message_edited();

-- 2) Reactions and per-user saved messages.
create table if not exists public.message_reactions (
    message_id uuid not null references public.messages(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    emoji text not null check (char_length(emoji) between 1 and 16),
    created_at timestamptz not null default now(),
    primary key (message_id, user_id, emoji)
);
create index if not exists message_reactions_message_idx on public.message_reactions(message_id);

create table if not exists public.message_stars (
    message_id uuid not null references public.messages(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (message_id, user_id)
);

alter table public.message_reactions enable row level security;
alter table public.message_stars enable row level security;
drop policy if exists "Members read message reactions" on public.message_reactions;
create policy "Members read message reactions" on public.message_reactions for select to authenticated using (
    exists (select 1 from public.messages m join public.conversation_members cm on cm.conversation_id=m.conversation_id
            where m.id=message_reactions.message_id and cm.user_id=(select auth.uid()))
);
drop policy if exists "Members add their own reactions" on public.message_reactions;
create policy "Members add their own reactions" on public.message_reactions for insert to authenticated with check (
    user_id=(select auth.uid()) and exists (
        select 1 from public.messages m join public.conversation_members cm on cm.conversation_id=m.conversation_id
        where m.id=message_reactions.message_id and cm.user_id=(select auth.uid()) and m.deleted_at is null
    )
);
drop policy if exists "Users remove their own reactions" on public.message_reactions;
create policy "Users remove their own reactions" on public.message_reactions for delete to authenticated using (user_id=(select auth.uid()));
drop policy if exists "Users read their own saved messages" on public.message_stars;
create policy "Users read their own saved messages" on public.message_stars for select to authenticated using (user_id=(select auth.uid()));
drop policy if exists "Users save messages in their chats" on public.message_stars;
create policy "Users save messages in their chats" on public.message_stars for insert to authenticated with check (
    user_id=(select auth.uid()) and exists (
        select 1 from public.messages m join public.conversation_members cm on cm.conversation_id=m.conversation_id
        where m.id=message_stars.message_id and cm.user_id=(select auth.uid())
    )
);
drop policy if exists "Users unsave their messages" on public.message_stars;
create policy "Users unsave their messages" on public.message_stars for delete to authenticated using (user_id=(select auth.uid()));

-- 3) Per-chat pinning. Any current member can pin/unpin; it never changes message ownership.
create or replace function public.ping_toggle_pin(p_message_id uuid, p_pin boolean)
returns void language plpgsql security definer set search_path = '' as $$
declare v_conversation uuid; v_me uuid := auth.uid();
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    select m.conversation_id into v_conversation from public.messages m where m.id=p_message_id and m.deleted_at is null;
    if v_conversation is null or not exists (
        select 1 from public.conversation_members cm where cm.conversation_id=v_conversation and cm.user_id=v_me
    ) then raise exception 'Message not found in one of your chats'; end if;
    update public.messages set pinned_at=case when p_pin then now() else null end,
        pinned_by=case when p_pin then v_me else null end where id=p_message_id;
end;
$$;
revoke all on function public.ping_toggle_pin(uuid, boolean) from public, anon;
grant execute on function public.ping_toggle_pin(uuid, boolean) to authenticated;

-- 4) Idempotent text send RPC. A retry after a lost network response returns the original row.
create or replace function public.ping_send_text(
    p_conversation_id uuid, p_body text, p_client_nonce uuid, p_reply_to_id uuid default null, p_forwarded_from_id uuid default null
) returns public.messages language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_row public.messages;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if char_length(btrim(coalesce(p_body,''))) not between 1 and 4000 then raise exception 'Message must be 1 to 4,000 characters'; end if;
    if not exists (select 1 from public.conversation_members cm where cm.conversation_id=p_conversation_id and cm.user_id=v_me) then
        raise exception 'You are not a member of this conversation';
    end if;
    if public.ping_conversation_has_blocked_pair(p_conversation_id, v_me) then raise exception 'This chat is unavailable'; end if;
    if p_reply_to_id is not null and not exists (
        select 1 from public.messages m where m.id=p_reply_to_id and m.conversation_id=p_conversation_id and m.deleted_at is null
    ) then raise exception 'Reply target is no longer available'; end if;
    if p_forwarded_from_id is not null and not exists (select 1 from public.messages m where m.id=p_forwarded_from_id and m.deleted_at is null) then
        raise exception 'Original message is no longer available';
    end if;
    insert into public.messages(conversation_id,sender_id,body,message_type,client_nonce,reply_to_id,forwarded_from_id)
    values (p_conversation_id,v_me,btrim(p_body),'text',p_client_nonce,p_reply_to_id,p_forwarded_from_id)
    on conflict (sender_id,client_nonce) do nothing;
    select * into v_row from public.messages where sender_id=v_me and client_nonce=p_client_nonce;
    if v_row.conversation_id <> p_conversation_id then raise exception 'Duplicate message nonce belongs to another conversation'; end if;
    return v_row;
end;
$$;
revoke all on function public.ping_send_text(uuid,text,uuid,uuid,uuid) from public, anon;
grant execute on function public.ping_send_text(uuid,text,uuid,uuid,uuid) to authenticated;

-- 5) Server-side chat search. Only conversations belonging to the caller are searched.
create or replace function public.ping_search_messages(p_query text)
returns table(message_id uuid, conversation_id uuid, conversation_name text, sender_name text, body text, created_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select m.id, c.id,
        case when c.is_group then c.name else coalesce(other_profile.display_name, other_profile.username, 'Ping chat') end,
        coalesce(sender.display_name, 'Ping user'), m.body, m.created_at
    from public.messages m
    join public.conversations c on c.id=m.conversation_id
    join public.conversation_members mine on mine.conversation_id=c.id and mine.user_id=(select auth.uid())
    join public.profiles sender on sender.id=m.sender_id
    left join lateral (
        select p.display_name,p.username from public.conversation_members cm join public.profiles p on p.id=cm.user_id
        where cm.conversation_id=c.id and cm.user_id <> (select auth.uid()) order by cm.joined_at limit 1
    ) other_profile on true
    where (select auth.uid()) is not null and length(btrim(coalesce(p_query,''))) between 2 and 80
      and m.deleted_at is null and m.message_type='text'
      and position(lower(btrim(p_query)) in lower(m.body)) > 0
    order by m.created_at desc limit 60;
$$;
revoke all on function public.ping_search_messages(text) from public, anon;
grant execute on function public.ping_search_messages(text) to authenticated;

-- 6) 24-hour text/photo status updates. Status content expires automatically from reads.
create table if not exists public.ping_statuses (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles(id) on delete cascade,
    body text not null default '' check (char_length(body) <= 500),
    media_path text,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '24 hours'),
    check (char_length(btrim(body)) > 0 or media_path is not null)
);
create index if not exists ping_statuses_expiry_idx on public.ping_statuses(expires_at desc);
alter table public.ping_statuses enable row level security;
drop policy if exists "Users view unexpired statuses" on public.ping_statuses;
create policy "Users view unexpired statuses" on public.ping_statuses for select to authenticated using (
    expires_at > now() and not exists (
        select 1 from public.user_blocks b where
        (b.blocker_id=(select auth.uid()) and b.blocked_id=ping_statuses.user_id)
        or (b.blocker_id=ping_statuses.user_id and b.blocked_id=(select auth.uid()))
    )
);
drop policy if exists "Users publish own statuses" on public.ping_statuses;
create policy "Users publish own statuses" on public.ping_statuses for insert to authenticated with check (
    user_id=(select auth.uid()) and expires_at > now() and expires_at <= now()+interval '24 hours 5 minutes'
);
drop policy if exists "Users delete own statuses" on public.ping_statuses;
create policy "Users delete own statuses" on public.ping_statuses for delete to authenticated using (user_id=(select auth.uid()));

-- 7) Push token registry. FCM is optional; the app remains fully usable without Firebase setup.
create table if not exists public.ping_push_tokens (
    user_id uuid not null references public.profiles(id) on delete cascade,
    token text not null,
    platform text not null default 'android' check (platform='android'),
    updated_at timestamptz not null default now(),
    primary key(user_id, token)
);
alter table public.ping_push_tokens enable row level security;
drop policy if exists "Users manage their own push tokens" on public.ping_push_tokens;
create policy "Users manage their own push tokens" on public.ping_push_tokens for all to authenticated
    using(user_id=(select auth.uid())) with check(user_id=(select auth.uid()));

-- Keep grants narrow. New tables do not inherit broad access from older policies.
grant select, insert, delete on public.message_reactions to authenticated;
grant select, insert, delete on public.message_stars to authenticated;
grant select, insert, delete on public.ping_statuses to authenticated;
grant select, insert, delete on public.ping_push_tokens to authenticated;
grant insert (attachment_name, attachment_mime, attachment_size) on public.messages to authenticated;
grant update(body) on public.messages to authenticated;
grant update(pinned_at,pinned_by) on public.messages to authenticated;

-- Message edit: only the author may update the body of a non-deleted message.
drop policy if exists "Senders edit message bodies" on public.messages;
create policy "Senders edit message bodies" on public.messages for update to authenticated
    using(sender_id=(select auth.uid()) and deleted_at is null)
    with check(sender_id=(select auth.uid()) and deleted_at is null);

-- 8) Expand the private media bucket for bounded file, voice-note and video sharing.
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('ping-media','ping-media',false,26214400,array[
    'image/jpeg','image/png','image/webp',
    'application/pdf','application/rtf','application/zip','application/octet-stream',
    'application/msword','application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.ms-excel','application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'application/vnd.ms-powerpoint','application/vnd.openxmlformats-officedocument.presentationml.presentation',
    'text/plain','text/csv',
    'audio/mp4','audio/m4a','audio/x-m4a','audio/aac','audio/mpeg','audio/ogg','audio/3gpp','audio/wav','audio/webm',
    'video/mp4','video/webm','video/quicktime'
])
on conflict(id) do update set public=false,file_size_limit=26214400,allowed_mime_types=excluded.allowed_mime_types;

drop policy if exists "Ping members upload conversation images" on storage.objects;
drop policy if exists "Ping members upload conversation media" on storage.objects;
create policy "Ping members upload conversation media" on storage.objects for insert to authenticated with check (
    bucket_id='ping-media' and (
        exists (select 1 from public.conversation_members cm where cm.user_id=(select auth.uid())
            and cm.conversation_id::text=(storage.foldername(name))[1])
        or ((storage.foldername(name))[1]='status' and (storage.foldername(name))[2]=(select auth.uid())::text)
    )
);
drop policy if exists "Ping members view conversation images" on storage.objects;
drop policy if exists "Ping members view conversation media" on storage.objects;
create policy "Ping members view conversation media" on storage.objects for select to authenticated using (
    bucket_id='ping-media' and (
        exists (select 1 from public.conversation_members cm where cm.user_id=(select auth.uid())
            and cm.conversation_id::text=(storage.foldername(name))[1])
        or exists (select 1 from public.ping_statuses s where s.media_path=name and s.expires_at>now()
            and not exists (select 1 from public.user_blocks b where
                (b.blocker_id=(select auth.uid()) and b.blocked_id=s.user_id)
                or (b.blocker_id=s.user_id and b.blocked_id=(select auth.uid()))))
    )
);
drop policy if exists "Ping owners delete conversation media" on storage.objects;
create policy "Ping owners delete conversation media" on storage.objects for delete to authenticated using (
    bucket_id='ping-media' and (
        exists (select 1 from public.conversation_members cm where cm.user_id=(select auth.uid())
            and cm.conversation_id::text=(storage.foldername(name))[1] and cm.role='owner')
        or ((storage.foldername(name))[1]='status' and (storage.foldername(name))[2]=(select auth.uid())::text)
    )
);

-- Optional cleanup function for old status rows; rows are already hidden as soon as they expire.
create or replace function public.ping_cleanup_expired_statuses()
returns integer language plpgsql security definer set search_path = '' as $$
declare v_count integer;
begin
    delete from public.ping_statuses where expires_at < now() - interval '7 days';
    get diagnostics v_count = row_count;
    return v_count;
end;
$$;
revoke all on function public.ping_cleanup_expired_statuses() from public, anon, authenticated;

-- Ensure private Realtime events are available for reactions and status changes if subscribed later.
do $$ begin
    alter publication supabase_realtime add table public.message_reactions;
exception when duplicate_object then null; end $$;
do $$ begin
    alter publication supabase_realtime add table public.ping_statuses;
exception when duplicate_object then null; end $$;

-- Tell PostgREST to refresh its schema cache after this migration.
notify pgrst, 'reload schema';

-- Public status list RPC returns only the minimal profile fields needed by status viewers.
-- Statuses are visible to the owner and to people who share at least one conversation with them.
create or replace function public.ping_list_statuses()
returns table(
    id uuid, user_id uuid, body text, media_path text, created_at timestamptz,
    expires_at timestamptz, display_name text, username text
)
language sql stable security definer set search_path = '' as $$
    select s.id, s.user_id, s.body, s.media_path, s.created_at, s.expires_at,
           p.display_name, p.username
    from public.ping_statuses s
    join public.profiles p on p.id=s.user_id
    where (select auth.uid()) is not null and s.expires_at > now()
      and (s.user_id=(select auth.uid()) or exists (
          select 1 from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
          where mine.user_id=(select auth.uid()) and theirs.user_id=s.user_id
      ))
      and not exists (
          select 1 from public.user_blocks b where
          (b.blocker_id=(select auth.uid()) and b.blocked_id=s.user_id)
          or (b.blocker_id=s.user_id and b.blocked_id=(select auth.uid()))
      )
    order by s.created_at desc limit 100;
$$;
revoke all on function public.ping_list_statuses() from public, anon;
grant execute on function public.ping_list_statuses() to authenticated;

-- Replace broad status visibility with mutual-chat visibility for the table API too.
drop policy if exists "Users view unexpired statuses" on public.ping_statuses;
create policy "Users view contact statuses" on public.ping_statuses for select to authenticated using (
    expires_at > now() and (user_id=(select auth.uid()) or exists (
        select 1 from public.conversation_members mine
        join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
        where mine.user_id=(select auth.uid()) and theirs.user_id=ping_statuses.user_id
    )) and not exists (
        select 1 from public.user_blocks b where
        (b.blocker_id=(select auth.uid()) and b.blocked_id=ping_statuses.user_id)
        or (b.blocker_id=ping_statuses.user_id and b.blocked_id=(select auth.uid()))
    )
);

-- SECURITY DEFINER helper is used by status and storage policies so they can check
-- both sides of a shared chat without granting clients membership enumeration.
create or replace function public.ping_can_view_status(p_owner_id uuid)
returns boolean language sql stable security definer set search_path = '' as $$
    select (select auth.uid()) is not null and (
        p_owner_id=(select auth.uid()) or exists (
            select 1 from public.conversation_members mine
            join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
            where mine.user_id=(select auth.uid()) and theirs.user_id=p_owner_id
        )
    ) and not exists (
        select 1 from public.user_blocks b where
        (b.blocker_id=(select auth.uid()) and b.blocked_id=p_owner_id)
        or (b.blocker_id=p_owner_id and b.blocked_id=(select auth.uid()))
    );
$$;
revoke all on function public.ping_can_view_status(uuid) from public, anon;
grant execute on function public.ping_can_view_status(uuid) to authenticated;

-- Ensure status media follows the same mutual-conversation and block rules as status rows.
drop policy if exists "Ping members view conversation media" on storage.objects;
create policy "Ping members view conversation media" on storage.objects for select to authenticated using (
    bucket_id='ping-media' and (
        exists (select 1 from public.conversation_members cm where cm.user_id=(select auth.uid())
            and cm.conversation_id::text=(storage.foldername(name))[1])
        or exists (select 1 from public.ping_statuses s where s.media_path=name and s.expires_at>now()
            and public.ping_can_view_status(s.user_id))
    )
);

drop policy if exists "Users view contact statuses" on public.ping_statuses;
create policy "Users view contact statuses" on public.ping_statuses for select to authenticated
    using(expires_at > now() and public.ping_can_view_status(user_id));

create or replace function public.ping_list_statuses()
returns table(
    id uuid, user_id uuid, body text, media_path text, created_at timestamptz,
    expires_at timestamptz, display_name text, username text
)
language sql stable security definer set search_path = '' as $$
    select s.id, s.user_id, s.body, s.media_path, s.created_at, s.expires_at,
           p.display_name, p.username
    from public.ping_statuses s
    join public.profiles p on p.id=s.user_id
    where s.expires_at > now() and public.ping_can_view_status(s.user_id)
    order by s.created_at desc limit 100;
$$;
revoke all on function public.ping_list_statuses() from public, anon;
grant execute on function public.ping_list_statuses() to authenticated;

create or replace function public.ping_send_text(
    p_conversation_id uuid, p_body text, p_client_nonce uuid, p_reply_to_id uuid default null, p_forwarded_from_id uuid default null
) returns public.messages language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_row public.messages;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if char_length(btrim(coalesce(p_body,''))) not between 1 and 4000 then raise exception 'Message must be 1 to 4,000 characters'; end if;
    if not exists (select 1 from public.conversation_members cm where cm.conversation_id=p_conversation_id and cm.user_id=v_me) then
        raise exception 'You are not a member of this conversation';
    end if;
    if public.ping_conversation_has_blocked_pair(p_conversation_id, v_me) then raise exception 'This chat is unavailable'; end if;
    if p_reply_to_id is not null and not exists (
        select 1 from public.messages m where m.id=p_reply_to_id and m.conversation_id=p_conversation_id and m.deleted_at is null
    ) then raise exception 'Reply target is no longer available'; end if;
    if p_forwarded_from_id is not null and not exists (
        select 1 from public.messages m join public.conversation_members cm on cm.conversation_id=m.conversation_id
        where m.id=p_forwarded_from_id and m.deleted_at is null and cm.user_id=v_me
    ) then raise exception 'Original message is not available to you'; end if;
    insert into public.messages(conversation_id,sender_id,body,message_type,client_nonce,reply_to_id,forwarded_from_id)
    values (p_conversation_id,v_me,btrim(p_body),'text',p_client_nonce,p_reply_to_id,p_forwarded_from_id)
    on conflict (sender_id,client_nonce) do nothing;
    select * into v_row from public.messages where sender_id=v_me and client_nonce=p_client_nonce;
    if v_row.conversation_id <> p_conversation_id then raise exception 'Duplicate message nonce belongs to another conversation'; end if;
    return v_row;
end;
$$;
revoke all on function public.ping_send_text(uuid,text,uuid,uuid,uuid) from public, anon;
grant execute on function public.ping_send_text(uuid,text,uuid,uuid,uuid) to authenticated;

notify pgrst, 'reload schema';
