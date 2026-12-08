-- Own Connect v1.0.0: secure group creation and membership RPCs.
-- Run once in Supabase SQL Editor after migrations 001-007.

create or replace function public.create_group_conversation(group_title text, member_ids uuid[] default '{}'::uuid[])
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller_id uuid := auth.uid();
  new_id uuid;
  requested_count integer;
  valid_count integer;
begin
  if caller_id is null then
    raise exception 'Authentication required.';
  end if;
  if group_title is null or length(trim(group_title)) < 2 or length(trim(group_title)) > 60 then
    raise exception 'Group name must be between 2 and 60 characters.';
  end if;
  requested_count := coalesce(cardinality(member_ids), 0);
  if requested_count > 100 then
    raise exception 'A group can include at most 100 invited members at a time.';
  end if;
  select count(distinct p.id) into valid_count
  from public.profiles p
  where p.id = any(coalesce(member_ids, '{}'::uuid[]))
    and p.id <> caller_id;
  if valid_count <> (select count(distinct x) from unnest(coalesce(member_ids, '{}'::uuid[])) x where x <> caller_id) then
    raise exception 'One or more selected members do not exist.';
  end if;

  insert into public.conversations (title, is_group, created_by)
  values (trim(group_title), true, caller_id)
  returning id into new_id;

  insert into public.conversation_members (conversation_id, user_id, role)
  values (new_id, caller_id, 'owner');

  insert into public.conversation_members (conversation_id, user_id, role)
  select new_id, p.id, 'member'
  from public.profiles p
  where p.id = any(coalesce(member_ids, '{}'::uuid[]))
    and p.id <> caller_id
  on conflict do nothing;

  return new_id;
end;
$$;

create or replace function public.add_group_member(target_conversation uuid, target_user uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller_id uuid := auth.uid();
  group_record public.conversations%rowtype;
  caller_role text;
  member_count integer;
begin
  if caller_id is null then
    raise exception 'Authentication required.';
  end if;
  select * into group_record
  from public.conversations
  where id = target_conversation and is_group = true;
  if not found then
    raise exception 'Group not found.';
  end if;

  select role into caller_role
  from public.conversation_members
  where conversation_id = target_conversation and user_id = caller_id;
  if caller_role is null or caller_role not in ('owner', 'admin') then
    raise exception 'Only group admins can add members.';
  end if;
  if not exists (select 1 from public.profiles where id = target_user) then
    raise exception 'Member not found.';
  end if;

  select count(*) into member_count
  from public.conversation_members
  where conversation_id = target_conversation;
  if member_count >= 101 then
    raise exception 'This group has reached its 101-member limit.';
  end if;

  insert into public.conversation_members (conversation_id, user_id, role)
  values (target_conversation, target_user, 'member')
  on conflict do nothing;
end;
$$;

revoke all on function public.create_group_conversation(text, uuid[]) from public;
revoke all on function public.add_group_member(uuid, uuid) from public;
grant execute on function public.create_group_conversation(text, uuid[]) to authenticated;
grant execute on function public.add_group_member(uuid, uuid) to authenticated;

grant select (id, title, is_group, created_at) on table public.conversations to authenticated;
grant select (conversation_id, user_id, role, last_read_at, joined_at) on table public.conversation_members to authenticated;
