-- Own Connect v0.8.0: robust profile directory access and unlimited invited members.
-- Run once in Supabase SQL Editor. Safe to run after migrations 001-005.

alter table public.profiles
  add column if not exists last_seen_at timestamptz;

grant usage on schema public to authenticated;
grant select (id, display_name, bio) on table public.profiles to authenticated;
grant select (last_seen_at) on table public.profiles to authenticated;
grant update (last_seen_at) on table public.profiles to authenticated;
grant update (last_read_at) on table public.conversation_members to authenticated;

drop policy if exists "Users update own conversation read receipt" on public.conversation_members;
create policy "Users update own conversation read receipt"
  on public.conversation_members for update to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

drop policy if exists "Profiles visible to authenticated members" on public.profiles;
create policy "Profiles visible to authenticated members"
  on public.profiles for select to authenticated using (true);

-- Remove the previous hard member cap. Signups remain invitation-only.
create or replace function public.handle_invited_user_signup()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  supplied_code text;
  matching_invite uuid;
begin
  supplied_code := coalesce(new.raw_user_meta_data ->> 'invite_code', '');
  if supplied_code = '' then
    raise exception 'An invitation code is required.';
  end if;

  select id into matching_invite
  from public.invite_codes
  where code_hash = encode(extensions.digest(supplied_code, 'sha256'), 'hex')
    and uses < max_uses
    and (expires_at is null or expires_at > now())
  for update;

  if matching_invite is null then
    raise exception 'Invitation code is invalid, expired, or already used.';
  end if;

  update public.invite_codes set uses = uses + 1 where id = matching_invite;

  insert into public.profiles (id, display_name)
  values (new.id, coalesce(new.raw_user_meta_data ->> 'display_name', ''));

  return new;
end;
$$;

update public.app_settings
set max_users = 2147483647, updated_at = now()
where id = true;
