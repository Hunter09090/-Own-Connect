-- Own Connect v1.10.0: secure direct-call signaling foundation.
-- This stores call invitations and WebRTC signaling packets only.
-- Media streams remain peer-to-peer; do not store audio/video in Supabase.

create table if not exists public.call_sessions (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  caller_id uuid not null references auth.users(id) on delete cascade,
  callee_id uuid not null references auth.users(id) on delete cascade,
  call_type text not null check (call_type in ('audio','video')),
  status text not null default 'ringing'
    check (status in ('ringing','accepted','rejected','ended','missed','cancelled')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  ended_at timestamptz,
  check (caller_id <> callee_id)
);

create index if not exists call_sessions_callee_status_idx
  on public.call_sessions (callee_id, status, created_at desc);
create index if not exists call_sessions_caller_status_idx
  on public.call_sessions (caller_id, status, created_at desc);
create unique index if not exists call_sessions_one_active_per_conversation
  on public.call_sessions (conversation_id)
  where status in ('ringing','accepted');

create table if not exists public.call_signals (
  id bigint generated always as identity primary key,
  call_id uuid not null references public.call_sessions(id) on delete cascade,
  sender_id uuid not null references auth.users(id) on delete cascade,
  signal_type text not null
    check (signal_type in ('offer','answer','ice_candidate','hangup','busy')),
  payload jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create index if not exists call_signals_call_created_idx
  on public.call_signals (call_id, created_at);

alter table public.call_sessions enable row level security;
alter table public.call_signals enable row level security;

drop policy if exists "Call participants read sessions" on public.call_sessions;
create policy "Call participants read sessions"
  on public.call_sessions for select to authenticated
  using (
    public.is_conversation_member(conversation_id)
    and (caller_id = (select auth.uid()) or callee_id = (select auth.uid()))
  );

drop policy if exists "Members invite direct call peer" on public.call_sessions;
create policy "Members invite direct call peer"
  on public.call_sessions for insert to authenticated
  with check (
    caller_id = (select auth.uid())
    and public.is_conversation_member(conversation_id)
    and exists (
      select 1 from public.conversation_members cm
      where cm.conversation_id = call_sessions.conversation_id
        and cm.user_id = call_sessions.callee_id
    )
    and exists (
      select 1 from public.conversations c
      where c.id = call_sessions.conversation_id and c.is_group = false
    )
  );

drop policy if exists "Call participants update sessions" on public.call_sessions;
create policy "Call participants update sessions"
  on public.call_sessions for update to authenticated
  using (
    public.is_conversation_member(conversation_id)
    and (caller_id = (select auth.uid()) or callee_id = (select auth.uid()))
  )
  with check (
    public.is_conversation_member(conversation_id)
    and (caller_id = (select auth.uid()) or callee_id = (select auth.uid()))
  );

drop policy if exists "Call participants read signals" on public.call_signals;
create policy "Call participants read signals"
  on public.call_signals for select to authenticated
  using (
    exists (
      select 1 from public.call_sessions cs
      where cs.id = call_signals.call_id
        and (cs.caller_id = (select auth.uid()) or cs.callee_id = (select auth.uid()))
        and public.is_conversation_member(cs.conversation_id)
    )
  );

drop policy if exists "Call participants send signals" on public.call_signals;
create policy "Call participants send signals"
  on public.call_signals for insert to authenticated
  with check (
    sender_id = (select auth.uid())
    and exists (
      select 1 from public.call_sessions cs
      where cs.id = call_signals.call_id
        and (cs.caller_id = (select auth.uid()) or cs.callee_id = (select auth.uid()))
        and public.is_conversation_member(cs.conversation_id)
    )
  );

grant select, insert, update on public.call_sessions to authenticated;
grant select, insert on public.call_signals to authenticated;
grant usage, select on sequence public.call_signals_id_seq to authenticated;

notify pgrst, 'reload schema';
