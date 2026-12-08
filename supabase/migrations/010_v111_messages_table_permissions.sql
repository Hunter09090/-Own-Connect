-- Own Connect v1.1.1: restore authenticated table privileges for messages.
-- Run once in Supabase SQL Editor after migrations 001-009.
-- RLS policies from migration 001 continue to restrict which rows each member can access.

grant usage on schema public to authenticated;
grant select, insert, update, delete on table public.messages to authenticated;
