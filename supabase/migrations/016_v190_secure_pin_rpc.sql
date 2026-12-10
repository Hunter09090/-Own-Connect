-- Own Connect v1.9.0: secure pin RPCs.
-- Run once in Supabase SQL Editor. Existing messages and pins are preserved.
-- RPCs avoid direct PostgREST table privilege failures while enforcing membership.

grant usage on schema public to authenticated;
grant all privileges on table public.pinned_messages to authenticated;

create or replace function public.get_pinned_message_ids(p_conversation_id uuid)
returns table(message_id uuid)
language sql
security definer
set search_path = public
as $$
  select pm.message_id
  from public.pinned_messages pm
  where pm.conversation_id = p_conversation_id
    and auth.uid() is not null
    and public.is_conversation_member(p_conversation_id);
$$;

create or replace function public.toggle_message_pin(
  p_conversation_id uuid,
  p_message_id uuid
)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
  already_pinned boolean;
begin
  if auth.uid() is null then
    raise exception 'Authentication required';
  end if;

  if not public.is_conversation_member(p_conversation_id) then
    raise exception 'You are not a member of this conversation';
  end if;

  if not exists (
    select 1 from public.messages m
    where m.id = p_message_id
      and m.conversation_id = p_conversation_id
  ) then
    raise exception 'Message does not belong to this conversation';
  end if;

  select exists (
    select 1 from public.pinned_messages pm
    where pm.conversation_id = p_conversation_id
      and pm.message_id = p_message_id
  ) into already_pinned;

  if already_pinned then
    delete from public.pinned_messages
    where conversation_id = p_conversation_id
      and message_id = p_message_id;
    return false;
  else
    insert into public.pinned_messages(conversation_id, message_id, pinned_by)
    values (p_conversation_id, p_message_id, auth.uid())
    on conflict (conversation_id, message_id) do nothing;
    return true;
  end if;
end;
$$;

revoke all on function public.get_pinned_message_ids(uuid) from public, anon;
revoke all on function public.toggle_message_pin(uuid, uuid) from public, anon;
grant execute on function public.get_pinned_message_ids(uuid) to authenticated;
grant execute on function public.toggle_message_pin(uuid, uuid) to authenticated;

notify pgrst, 'reload schema';
