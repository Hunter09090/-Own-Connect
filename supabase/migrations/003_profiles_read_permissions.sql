-- Own Connect v0.5.0: grant the authenticated app access to the public member directory.
-- Fixes: permission denied for table profiles.
-- Run once in Supabase SQL Editor.

grant usage on schema public to authenticated;
grant select (id, display_name, bio) on table public.profiles to authenticated;

drop policy if exists "Profiles visible to authenticated members" on public.profiles;
create policy "Profiles visible to authenticated members"
  on public.profiles
  for select
  to authenticated
  using (true);
