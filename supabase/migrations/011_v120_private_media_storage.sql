-- Own Connect v1.2.0: private media storage for conversation attachments.
-- Run once in Supabase SQL Editor after migrations 001-010.
-- Object paths use: {conversation_id}/{uploader_user_id}/{random_filename}

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'own-connect-media',
  'own-connect-media',
  false,
  15728640,
  array[
    'image/jpeg','image/png','image/webp','image/gif',
    'application/pdf','text/plain','application/zip',
    'application/msword',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.ms-excel',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'application/vnd.ms-powerpoint',
    'application/vnd.openxmlformats-officedocument.presentationml.presentation'
  ]::text[]
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "Own Connect members upload conversation media" on storage.objects;
create policy "Own Connect members upload conversation media"
on storage.objects for insert to authenticated
with check (
  bucket_id = 'own-connect-media'
  and (storage.foldername(name))[2] = (select auth.uid())::text
  and exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id::text = (storage.foldername(name))[1]
      and cm.user_id = (select auth.uid())
  )
);

drop policy if exists "Own Connect members read conversation media" on storage.objects;
create policy "Own Connect members read conversation media"
on storage.objects for select to authenticated
using (
  bucket_id = 'own-connect-media'
  and exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id::text = (storage.foldername(name))[1]
      and cm.user_id = (select auth.uid())
  )
);

drop policy if exists "Own Connect users delete own media" on storage.objects;
create policy "Own Connect users delete own media"
on storage.objects for delete to authenticated
using (
  bucket_id = 'own-connect-media'
  and (storage.foldername(name))[2] = (select auth.uid())::text
  and exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id::text = (storage.foldername(name))[1]
      and cm.user_id = (select auth.uid())
  )
);
