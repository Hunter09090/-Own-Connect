-- Own Connect v0.9.0: profile editing permissions.
-- Run once in Supabase SQL Editor after migrations 001-006.

grant update (display_name, bio) on table public.profiles to authenticated;
grant select (id, display_name, bio) on table public.profiles to authenticated;
