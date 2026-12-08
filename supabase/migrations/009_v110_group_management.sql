-- Own Connect v1.1.0: complete group administration.
-- Run once in Supabase SQL Editor after migrations 001-008.

create or replace function public.group_members(target_conversation uuid)
returns table(user_id uuid, display_name text, bio text, role text, joined_at timestamptz)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null or not exists (
    select 1 from public.conversation_members cm
    where cm.conversation_id = target_conversation and cm.user_id = auth.uid()
  ) then
    raise exception 'You are not a member of this group.';
  end if;
  return query
    select cm.user_id, p.display_name, p.bio, cm.role, cm.joined_at
    from public.conversation_members cm
    join public.profiles p on p.id = cm.user_id
    where cm.conversation_id = target_conversation
    order by case cm.role when 'owner' then 0 when 'admin' then 1 else 2 end, p.display_name;
end;
$$;

create or replace function public.add_group_member(target_conversation uuid, target_user uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare caller_id uuid := auth.uid(); caller_role text; member_count integer;
begin
  if caller_id is null then raise exception 'Authentication required.'; end if;
  perform 1 from public.conversations c where c.id = target_conversation and c.is_group = true for update;
  if not found then raise exception 'Group not found.'; end if;
  select cm.role into caller_role from public.conversation_members cm
    where cm.conversation_id = target_conversation and cm.user_id = caller_id;
  if caller_role is null or caller_role not in ('owner','admin') then
    raise exception 'Only group admins can add members.';
  end if;
  if not exists (select 1 from public.profiles p where p.id = target_user) then
    raise exception 'Member not found.';
  end if;
  if exists (select 1 from public.conversation_members cm where cm.conversation_id=target_conversation and cm.user_id=target_user) then
    raise exception 'This member is already in the group.';
  end if;
  select count(*) into member_count from public.conversation_members cm where cm.conversation_id=target_conversation;
  if member_count >= 101 then raise exception 'This group has reached its 101-member limit.'; end if;
  insert into public.conversation_members(conversation_id,user_id,role)
    values(target_conversation,target_user,'member');
end;
$$;

create or replace function public.remove_group_member(target_conversation uuid, target_user uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare caller_id uuid := auth.uid(); caller_role text; target_role text;
begin
  if caller_id is null then raise exception 'Authentication required.'; end if;
  select cm.role into caller_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=caller_id;
  if caller_role is null or caller_role not in ('owner','admin') then raise exception 'Only group admins can remove members.'; end if;
  select cm.role into target_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=target_user;
  if target_role is null then raise exception 'Member not found in this group.'; end if;
  if target_role='owner' then raise exception 'The group owner cannot be removed.'; end if;
  if caller_role='admin' and target_role='admin' then raise exception 'Admins cannot remove another admin.'; end if;
  delete from public.conversation_members where conversation_id=target_conversation and user_id=target_user;
end;
$$;

create or replace function public.set_group_member_role(target_conversation uuid, target_user uuid, new_role text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare caller_role text; target_role text;
begin
  if auth.uid() is null then raise exception 'Authentication required.'; end if;
  select cm.role into caller_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=auth.uid();
  if caller_role is distinct from 'owner' then raise exception 'Only the group owner can change admin roles.'; end if;
  if new_role not in ('admin','member') then raise exception 'Role must be admin or member.'; end if;
  select cm.role into target_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=target_user;
  if target_role is null or target_role='owner' then raise exception 'Choose another group member.'; end if;
  update public.conversation_members set role=new_role
    where conversation_id=target_conversation and user_id=target_user;
end;
$$;

create or replace function public.transfer_group_ownership(target_conversation uuid, target_user uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null or not exists (
    select 1 from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=auth.uid() and cm.role='owner'
  ) then raise exception 'Only the group owner can transfer ownership.'; end if;
  if target_user=auth.uid() or not exists (
    select 1 from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=target_user
  ) then raise exception 'Choose another current group member.'; end if;
  update public.conversation_members set role='admin'
    where conversation_id=target_conversation and user_id=auth.uid();
  update public.conversation_members set role='owner'
    where conversation_id=target_conversation and user_id=target_user;
  update public.conversations set created_by=target_user
    where id=target_conversation and is_group=true;
end;
$$;

create or replace function public.leave_group(target_conversation uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare caller_role text;
begin
  select cm.role into caller_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=auth.uid();
  if caller_role is null then raise exception 'You are not a member of this group.'; end if;
  if caller_role='owner' then raise exception 'Transfer ownership before leaving the group.'; end if;
  delete from public.conversation_members where conversation_id=target_conversation and user_id=auth.uid();
end;
$$;

create or replace function public.rename_group(target_conversation uuid, new_title text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare caller_role text;
begin
  if new_title is null or length(trim(new_title))<2 or length(trim(new_title))>60 then
    raise exception 'Group name must be between 2 and 60 characters.';
  end if;
  select cm.role into caller_role from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=auth.uid();
  if caller_role is null or caller_role not in ('owner','admin') then
    raise exception 'Only group admins can rename this group.';
  end if;
  update public.conversations set title=trim(new_title), updated_at=now()
    where id=target_conversation and is_group=true;
end;
$$;

create or replace function public.delete_group(target_conversation uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if not exists (
    select 1 from public.conversation_members cm
    where cm.conversation_id=target_conversation and cm.user_id=auth.uid() and cm.role='owner'
  ) then raise exception 'Only the group owner can delete this group.'; end if;
  delete from public.conversations where id=target_conversation and is_group=true;
end;
$$;

revoke all on function public.group_members(uuid) from public;
revoke all on function public.add_group_member(uuid,uuid) from public;
revoke all on function public.remove_group_member(uuid,uuid) from public;
revoke all on function public.set_group_member_role(uuid,uuid,text) from public;
revoke all on function public.transfer_group_ownership(uuid,uuid) from public;
revoke all on function public.leave_group(uuid) from public;
revoke all on function public.rename_group(uuid,text) from public;
revoke all on function public.delete_group(uuid) from public;
grant execute on function public.group_members(uuid) to authenticated;
grant execute on function public.add_group_member(uuid,uuid) to authenticated;
grant execute on function public.remove_group_member(uuid,uuid) to authenticated;
grant execute on function public.set_group_member_role(uuid,uuid,text) to authenticated;
grant execute on function public.transfer_group_ownership(uuid,uuid) to authenticated;
grant execute on function public.leave_group(uuid) to authenticated;
grant execute on function public.rename_group(uuid,text) to authenticated;
grant execute on function public.delete_group(uuid) to authenticated;
