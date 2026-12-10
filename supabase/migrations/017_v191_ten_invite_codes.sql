-- Own Connect v1.9.1: ten one-time invitation codes.
-- Run this file once in Supabase SQL Editor. Each code can be used once.
insert into public.invite_codes (code_hash, max_uses, uses, expires_at)
values
  (encode(extensions.digest('OC7K2P', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC4M8R', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OCN6T3', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC9W5H', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC2J7D', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OCP4X8', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC6R9M', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC3V5K', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC8D2N', 'sha256'), 'hex'), 1, 0, null),
  (encode(extensions.digest('OC5H7Q', 'sha256'), 'hex'), 1, 0, null)
on conflict (code_hash) do nothing;
