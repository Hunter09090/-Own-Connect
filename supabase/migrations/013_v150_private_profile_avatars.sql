-- Own Connect v1.5.0: private profile avatars.
-- Run once in Supabase SQL Editor after migrations 001-012.
-- Avatar object path: {auth_user_id}/{random_filename}

alter table public.profiles add column if not exists avatar_url text;

grant select (avatar_url) on table public.profiles to authenticated;
grant update (avatar_url) on table public.profiles to authenticated;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'own-connect-avatars',
  'own-connect-avatars',
  false,
  5242880,
  array['image/jpeg','image/png','image/webp']::text[]
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "Own Connect users upload own avatar" on storage.objects;
create policy "Own Connect users upload own avatar"
on storage.objects for insert to authenticated
with check (
  bucket_id = 'own-connect-avatars'
  and (storage.foldername(name))[1] = (select auth.uid())::text
);

drop policy if exists "Own Connect members read avatars" on storage.objects;
create policy "Own Connect members read avatars"
on storage.objects for select to authenticated
using (bucket_id = 'own-connect-avatars');

drop policy if exists "Own Connect users delete own avatar" on storage.objects;
create policy "Own Connect users delete own avatar"
on storage.objects for delete to authenticated
using (
  bucket_id = 'own-connect-avatars'
  and (storage.foldername(name))[1] = (select auth.uid())::text
);
