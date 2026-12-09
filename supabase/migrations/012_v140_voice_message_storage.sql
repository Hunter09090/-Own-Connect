-- Own Connect v1.4.0: allow private voice-note uploads.
-- Run once in Supabase SQL Editor after migration 011.
-- Voice recordings are stored as MPEG-4/AAC (.m4a) in the existing private media bucket.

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
    'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    'audio/mp4'
  ]::text[]
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;
