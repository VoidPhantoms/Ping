-- Ping 2.1: group administration, privacy-safe reports, account export/deletion support.
-- Apply AFTER 202612030001_ping_2_features.sql. Safe to re-run.

-- Group membership role model.
alter table public.conversation_members drop constraint if exists conversation_members_role_check;
alter table public.conversation_members add constraint conversation_members_role_check
    check (role in ('owner','admin','member'));

create or replace function public.ping_group_members(p_conversation_id uuid)
returns table(user_id uuid, username text, display_name text, role text, joined_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select cm.user_id, p.username, p.display_name, cm.role, cm.joined_at
    from public.conversation_members cm
    join public.profiles p on p.id=cm.user_id
    join public.conversations c on c.id=cm.conversation_id
    where cm.conversation_id=p_conversation_id and c.is_group
      and exists (select 1 from public.conversation_members mine
                  where mine.conversation_id=p_conversation_id and mine.user_id=(select auth.uid()))
    order by case cm.role when 'owner' then 0 when 'admin' then 1 else 2 end, cm.joined_at;
$$;
revoke all on function public.ping_group_members(uuid) from public, anon;
grant execute on function public.ping_group_members(uuid) to authenticated;

create or replace function public.ping_group_rename(p_conversation_id uuid, p_name text)
returns void language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_name text := btrim(coalesce(p_name,''));
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if char_length(v_name) not between 1 and 60 then raise exception 'Group name must be 1 to 60 characters'; end if;
    if not exists (select 1 from public.conversations c join public.conversation_members cm on cm.conversation_id=c.id
        where c.id=p_conversation_id and c.is_group and cm.user_id=v_me and cm.role in ('owner','admin')) then
        raise exception 'Only group owners and admins can rename this group';
    end if;
    update public.conversations set name=v_name, updated_at=now() where id=p_conversation_id and is_group;
end;
$$;
revoke all on function public.ping_group_rename(uuid,text) from public, anon;
grant execute on function public.ping_group_rename(uuid,text) to authenticated;

create or replace function public.ping_group_add_members(p_conversation_id uuid, p_member_ids uuid[])
returns integer language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_id uuid; v_added integer := 0;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if coalesce(array_length(p_member_ids,1),0) not between 1 and 49 then raise exception 'Choose 1 to 49 people'; end if;
    if not exists (select 1 from public.conversations c join public.conversation_members cm on cm.conversation_id=c.id
        where c.id=p_conversation_id and c.is_group and cm.user_id=v_me and cm.role in ('owner','admin')) then
        raise exception 'Only group owners and admins can add members';
    end if;
    foreach v_id in array p_member_ids loop
        if v_id=v_me then continue; end if;
        if not exists(select 1 from public.profiles where id=v_id) then continue; end if;
        if exists(select 1 from public.user_blocks b where
            (b.blocker_id=v_me and b.blocked_id=v_id) or (b.blocker_id=v_id and b.blocked_id=v_me)) then
            raise exception 'A blocked account cannot be added';
        end if;
        insert into public.conversation_members(conversation_id,user_id,role)
        values(p_conversation_id,v_id,'member') on conflict do nothing;
        if found then v_added := v_added+1; end if;
    end loop;
    return v_added;
end;
$$;
revoke all on function public.ping_group_add_members(uuid,uuid[]) from public, anon;
grant execute on function public.ping_group_add_members(uuid,uuid[]) to authenticated;

create or replace function public.ping_group_remove_member(p_conversation_id uuid, p_member_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_actor_role text; v_target_role text;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    select cm.role into v_actor_role from public.conversation_members cm
      join public.conversations c on c.id=cm.conversation_id
      where cm.conversation_id=p_conversation_id and cm.user_id=v_me and c.is_group;
    if v_actor_role is null then raise exception 'You are not a member of this group'; end if;
    select role into v_target_role from public.conversation_members where conversation_id=p_conversation_id and user_id=p_member_id;
    if v_target_role is null then raise exception 'Member not found'; end if;
    if p_member_id=v_me then
        if v_actor_role='owner' then raise exception 'Transfer group ownership before leaving'; end if;
    elsif v_actor_role not in ('owner','admin') then raise exception 'Only group admins can remove members';
    elsif v_actor_role='admin' and v_target_role in ('owner','admin') then raise exception 'Admins cannot remove an owner or another admin';
    elsif v_target_role='owner' then raise exception 'The owner cannot be removed';
    end if;
    delete from public.conversation_members where conversation_id=p_conversation_id and user_id=p_member_id;
end;
$$;
revoke all on function public.ping_group_remove_member(uuid,uuid) from public, anon;
grant execute on function public.ping_group_remove_member(uuid,uuid) to authenticated;

create or replace function public.ping_group_set_admin(p_conversation_id uuid, p_member_id uuid, p_make_admin boolean)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not exists(select 1 from public.conversation_members cm join public.conversations c on c.id=cm.conversation_id
        where cm.conversation_id=p_conversation_id and cm.user_id=(select auth.uid()) and cm.role='owner' and c.is_group) then
        raise exception 'Only the group owner can change administrator roles';
    end if;
    if not exists(select 1 from public.conversation_members cm join public.conversations c on c.id=cm.conversation_id
        where cm.conversation_id=p_conversation_id and cm.user_id=p_member_id and cm.role<>'owner' and c.is_group) then
        raise exception 'Choose a current non-owner member';
    end if;
    update public.conversation_members set role=case when p_make_admin then 'admin' else 'member' end
    where conversation_id=p_conversation_id and user_id=p_member_id and role<>'owner';
end;
$$;
revoke all on function public.ping_group_set_admin(uuid,uuid,boolean) from public, anon;
grant execute on function public.ping_group_set_admin(uuid,uuid,boolean) to authenticated;

create or replace function public.ping_group_transfer_owner(p_conversation_id uuid, p_new_owner_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not exists(select 1 from public.conversation_members cm join public.conversations c on c.id=cm.conversation_id
        where cm.conversation_id=p_conversation_id and cm.user_id=(select auth.uid()) and cm.role='owner' and c.is_group) then
        raise exception 'Only the current group owner can transfer ownership';
    end if;
    if p_new_owner_id=(select auth.uid()) then raise exception 'Choose another group member'; end if;
    if not exists(select 1 from public.conversation_members cm join public.conversations c on c.id=cm.conversation_id
        where cm.conversation_id=p_conversation_id and cm.user_id=p_new_owner_id and c.is_group) then
        raise exception 'New owner must already be a group member';
    end if;
    update public.conversation_members set role='admin' where conversation_id=p_conversation_id and user_id=(select auth.uid());
    update public.conversation_members set role='owner' where conversation_id=p_conversation_id and user_id=p_new_owner_id;
    update public.conversations set created_by=p_new_owner_id, updated_at=now() where id=p_conversation_id and is_group;
end;
$$;
revoke all on function public.ping_group_transfer_owner(uuid,uuid) from public, anon;
grant execute on function public.ping_group_transfer_owner(uuid,uuid) to authenticated;

-- Abuse reports: private to reporter, moderation-only fields cannot be changed by clients.
create table if not exists public.ping_user_reports (
    id uuid primary key default gen_random_uuid(),
    reporter_id uuid not null references public.profiles(id) on delete cascade,
    reported_user_id uuid not null references public.profiles(id) on delete cascade,
    conversation_id uuid references public.conversations(id) on delete set null,
    message_id uuid references public.messages(id) on delete set null,
    reason text not null check (reason in ('spam','harassment','impersonation','inappropriate','other')),
    details text not null default '' check (char_length(details)<=1000),
    created_at timestamptz not null default now(),
    status text not null default 'new' check(status in ('new','reviewing','closed')),
    check(reporter_id<>reported_user_id)
);
create index if not exists ping_user_reports_created_idx on public.ping_user_reports(created_at desc);
alter table public.ping_user_reports enable row level security;
drop policy if exists "Reporters submit reports" on public.ping_user_reports;
drop policy if exists "Reporters read their own reports" on public.ping_user_reports;
create policy "Reporters read their own reports" on public.ping_user_reports for select to authenticated
using(reporter_id=(select auth.uid()));
revoke insert, update, delete on public.ping_user_reports from authenticated;
grant select on public.ping_user_reports to authenticated;

create or replace function public.ping_report_user(
    p_reported_user_id uuid, p_reason text, p_details text default '',
    p_conversation_id uuid default null, p_message_id uuid default null
) returns uuid language plpgsql security definer set search_path = '' as $$
declare v_me uuid := auth.uid(); v_report_id uuid;
begin
    if v_me is null then raise exception 'Sign in is required'; end if;
    if p_reported_user_id is null or p_reported_user_id=v_me then raise exception 'Invalid report target'; end if;
    if p_reason not in ('spam','harassment','impersonation','inappropriate','other') then raise exception 'Choose a valid report reason'; end if;
    if char_length(coalesce(p_details,''))>1000 then raise exception 'Report details are too long'; end if;
    if (select count(*) from public.ping_user_reports r where r.reporter_id=v_me and r.reported_user_id=p_reported_user_id and r.created_at>now()-interval '24 hours')>=3 then
        raise exception 'You have already submitted several reports for this account recently';
    end if;
    if p_conversation_id is not null and not exists(select 1 from public.conversation_members mine
        join public.conversation_members target on target.conversation_id=mine.conversation_id
        where mine.conversation_id=p_conversation_id and mine.user_id=v_me and target.user_id=p_reported_user_id) then
        raise exception 'The reported account must be a member of the selected conversation';
    end if;
    if p_message_id is not null and not exists(select 1 from public.messages m join public.conversation_members cm on cm.conversation_id=m.conversation_id
        where m.id=p_message_id and m.sender_id=p_reported_user_id and cm.user_id=v_me
          and (p_conversation_id is null or m.conversation_id=p_conversation_id)) then
        raise exception 'The selected message is not from this person in your chat';
    end if;
    insert into public.ping_user_reports(reporter_id,reported_user_id,conversation_id,message_id,reason,details)
      values(v_me,p_reported_user_id,p_conversation_id,p_message_id,p_reason,left(btrim(coalesce(p_details,'')),1000))
      returning id into v_report_id;
    return v_report_id;
end;
$$;
revoke all on function public.ping_report_user(uuid,text,text,uuid,uuid) from public, anon;
grant execute on function public.ping_report_user(uuid,text,text,uuid,uuid) to authenticated;

-- User-directed export contains only profile data and conversations the caller belongs to.
create or replace function public.ping_export_my_data()
returns jsonb language sql stable security definer set search_path = '' as $$
    select jsonb_build_object(
        'exported_at', now(),
        'profile', (select to_jsonb(p) from public.profiles p where p.id=(select auth.uid())),
        'memberships', coalesce((select jsonb_agg(jsonb_build_object(
            'conversation_id',cm.conversation_id,'role',cm.role,'joined_at',cm.joined_at,
            'conversation_name',c.name,'is_group',c.is_group
        ) order by cm.joined_at) from public.conversation_members cm join public.conversations c on c.id=cm.conversation_id
          where cm.user_id=(select auth.uid())), '[]'::jsonb),
        'messages_in_my_conversations', coalesce((select jsonb_agg(jsonb_build_object(
            'id',m.id,'conversation_id',m.conversation_id,'sender_id',m.sender_id,'body',m.body,
            'message_type',m.message_type,'attachment_path',m.attachment_path,'attachment_name',m.attachment_name,
            'created_at',m.created_at,'edited_at',m.edited_at,'deleted_at',m.deleted_at
        ) order by m.created_at) from public.messages m where exists(
          select 1 from public.conversation_members cm where cm.conversation_id=m.conversation_id and cm.user_id=(select auth.uid())
        )), '[]'::jsonb),
        'statuses', coalesce((select jsonb_agg(to_jsonb(s)) from public.ping_statuses s where s.user_id=(select auth.uid())), '[]'::jsonb),
        'blocked_users', coalesce((select jsonb_agg(jsonb_build_object('blocked_id',b.blocked_id,'created_at',b.created_at))
          from public.user_blocks b where b.blocker_id=(select auth.uid())), '[]'::jsonb),
        'saved_messages', coalesce((select jsonb_agg(jsonb_build_object('message_id',s.message_id,'created_at',s.created_at))
          from public.message_stars s where s.user_id=(select auth.uid())), '[]'::jsonb),
        'my_reactions', coalesce((select jsonb_agg(jsonb_build_object('message_id',r.message_id,'emoji',r.emoji,'created_at',r.created_at))
          from public.message_reactions r where r.user_id=(select auth.uid())), '[]'::jsonb)
    ) where (select auth.uid()) is not null;
$$;
revoke all on function public.ping_export_my_data() from public, anon;
grant execute on function public.ping_export_my_data() to authenticated;

-- Auth deletion is performed by a server-only Edge Function. These FK actions let user-owned
-- messages cascade while keeping group history and conversations created by the deleted user.
alter table public.conversations alter column created_by drop not null;
alter table public.conversations drop constraint if exists conversations_created_by_fkey;
alter table public.conversations add constraint conversations_created_by_fkey
    foreign key(created_by) references public.profiles(id) on delete set null;
alter table public.messages drop constraint if exists messages_sender_id_fkey;
alter table public.messages add constraint messages_sender_id_fkey
    foreign key(sender_id) references public.profiles(id) on delete cascade;
alter table public.messages drop constraint if exists messages_pinned_by_fkey;
alter table public.messages add constraint messages_pinned_by_fkey
    foreign key(pinned_by) references public.profiles(id) on delete set null;

-- Preserve group continuity when the current owner deletes their account.
create or replace function public.ping_reassign_group_owner_before_profile_delete()
returns trigger language plpgsql security definer set search_path = '' as $$
declare v_group_id uuid; v_next_owner uuid;
begin
    for v_group_id in
        select cm.conversation_id from public.conversation_members cm
        join public.conversations c on c.id=cm.conversation_id
        where cm.user_id=old.id and cm.role='owner' and c.is_group
    loop
        select cm.user_id into v_next_owner from public.conversation_members cm
        where cm.conversation_id=v_group_id and cm.user_id<>old.id
        order by case cm.role when 'admin' then 0 else 1 end, cm.joined_at
        limit 1;
        if v_next_owner is null then
            delete from public.conversations where id=v_group_id;
        else
            update public.conversation_members set role='owner'
              where conversation_id=v_group_id and user_id=v_next_owner;
            update public.conversations set created_by=v_next_owner, updated_at=now() where id=v_group_id;
        end if;
        v_next_owner := null;
    end loop;
    return old;
end;
$$;
drop trigger if exists ping_reassign_group_owner_before_profile_delete_trigger on public.profiles;
create trigger ping_reassign_group_owner_before_profile_delete_trigger
before delete on public.profiles for each row
execute procedure public.ping_reassign_group_owner_before_profile_delete();

-- Service-role-only list of all Ping media owned by an account, including unreferenced uploads.
create or replace function public.ping_storage_paths_owned_by(p_user_id uuid)
returns table(bucket_id text, object_name text)
language sql stable security definer set search_path = '' as $$
    select o.bucket_id, o.name from storage.objects o where o.owner_id=p_user_id::text;
$$;
revoke all on function public.ping_storage_paths_owned_by(uuid) from public, anon, authenticated;
grant execute on function public.ping_storage_paths_owned_by(uuid) to service_role;

notify pgrst, 'reload schema';
