-- Own Connect v0.4.0: safe direct-message RPC
-- Run once in Supabase SQL Editor after 001_initial_schema.sql.

create or replace function public.create_direct_conversation(target_user uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller_id uuid := auth.uid();
  existing_id uuid;
  new_id uuid;
begin
  if caller_id is null then
    raise exception 'Authentication required.';
  end if;

  if target_user is null or target_user = caller_id then
    raise exception 'Choose another member.';
  end if;

  if not exists (
    select 1 from public.profiles p where p.id = target_user
  ) then
    raise exception 'Member not found.';
  end if;

  -- Reuse an existing one-to-one conversation if both users already share it.
  select c.id into existing_id
  from public.conversations c
  where c.is_group = false
    and exists (
      select 1 from public.conversation_members m
      where m.conversation_id = c.id and m.user_id = caller_id
    )
    and exists (
      select 1 from public.conversation_members m
      where m.conversation_id = c.id and m.user_id = target_user
    )
    and (
      select count(*) from public.conversation_members m
      where m.conversation_id = c.id
    ) = 2
  order by c.created_at
  limit 1;

  if existing_id is not null then
    return existing_id;
  end if;

  insert into public.conversations (created_by, is_group)
  values (caller_id, false)
  returning id into new_id;

  insert into public.conversation_members (conversation_id, user_id, role)
  values
    (new_id, caller_id, 'owner'),
    (new_id, target_user, 'member');

  return new_id;
end;
$$;

revoke all on function public.create_direct_conversation(uuid) from public;
grant execute on function public.create_direct_conversation(uuid) to authenticated;
