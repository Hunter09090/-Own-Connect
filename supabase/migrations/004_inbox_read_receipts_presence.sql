-- Own Connect v0.6.0: inbox read receipts and lightweight online presence.
-- Run once in Supabase SQL Editor before installing v0.6.0.

alter table public.profiles
  add column if not exists last_seen_at timestamptz;

grant select (last_seen_at) on table public.profiles to authenticated;
grant update (last_seen_at) on table public.profiles to authenticated;

grant update (last_read_at) on table public.conversation_members to authenticated;

drop policy if exists "Users update own conversation read receipt" on public.conversation_members;
create policy "Users update own conversation read receipt"
  on public.conversation_members
  for update
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));
