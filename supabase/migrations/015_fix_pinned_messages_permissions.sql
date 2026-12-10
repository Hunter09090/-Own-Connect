-- Own Connect v1.7.2: explicitly repair pinned_messages privileges.
-- Run once in Supabase SQL Editor after migration 014.
-- This changes permissions/policies only; existing messages and pins are preserved.

grant usage on schema public to authenticated;
grant select, insert, delete on table public.pinned_messages to authenticated;

alter table public.pinned_messages enable row level security;

drop policy if exists "Members read pinned messages" on public.pinned_messages;
create policy "Members read pinned messages"
  on public.pinned_messages for select to authenticated
  using (public.is_conversation_member(conversation_id));

drop policy if exists "Members pin messages" on public.pinned_messages;
create policy "Members pin messages"
  on public.pinned_messages for insert to authenticated
  with check (
    pinned_by = (select auth.uid())
    and public.is_conversation_member(conversation_id)
    and exists (
      select 1 from public.messages m
      where m.id = pinned_messages.message_id
        and m.conversation_id = pinned_messages.conversation_id
    )
  );

drop policy if exists "Members unpin messages" on public.pinned_messages;
create policy "Members unpin messages"
  on public.pinned_messages for delete to authenticated
  using (public.is_conversation_member(conversation_id));

notify pgrst, 'reload schema';
