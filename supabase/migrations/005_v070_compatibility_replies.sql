-- Own Connect v0.7.0 database compatibility and read receipts.
-- Run this migration once in Supabase SQL Editor.
-- Safe to run even if the v0.6.0 migration was already applied.

alter table public.profiles
  add column if not exists last_seen_at timestamptz;

grant select (last_seen_at) on table public.profiles to authenticated;
grant update (last_seen_at) on table public.profiles to authenticated;
grant update (last_read_at) on table public.conversation_members to authenticated;

drop policy if exists "Users update own conversation read receipt"
  on public.conversation_members;

create policy "Users update own conversation read receipt"
  on public.conversation_members
  for update
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

-- Reply support uses the reply_to column already defined in migration 001.
