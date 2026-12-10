-- Device-specific Firebase Cloud Messaging tokens for incoming call alerts.
create table if not exists public.user_push_tokens (
  fcm_token text primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  platform text not null default 'android' check (platform in ('android')),
  updated_at timestamptz not null default now()
);
create index if not exists user_push_tokens_user_id_idx on public.user_push_tokens(user_id);
alter table public.user_push_tokens enable row level security;
drop policy if exists "Users manage own push tokens" on public.user_push_tokens;
create policy "Users manage own push tokens" on public.user_push_tokens
  for all to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));
grant select, insert, update, delete on public.user_push_tokens to authenticated;
