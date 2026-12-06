-- Own Connect: Supabase schema (run in Supabase SQL Editor)
-- Designed for invite-only signup and member-controlled access.
-- Never commit real project keys or service-role secrets to this repository.

create extension if not exists pgcrypto;

create table if not exists public.app_settings (
  id boolean primary key default true check (id = true),
  max_users integer not null default 20 check (max_users >= 1),
  updated_at timestamptz not null default now()
);
insert into public.app_settings (id, max_users)
values (true, 20)
on conflict (id) do nothing;

create table if not exists public.invite_codes (
  id uuid primary key default gen_random_uuid(),
  code_hash text not null unique,
  max_uses integer not null default 1 check (max_uses > 0),
  uses integer not null default 0 check (uses >= 0),
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  created_by uuid references auth.users(id),
  check (uses <= max_uses)
);

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null default '',
  avatar_url text,
  bio text not null default '',
  is_admin boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  title text,
  is_group boolean not null default false,
  created_by uuid not null references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.conversation_members (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null default 'member' check (role in ('owner','admin','member')),
  joined_at timestamptz not null default now(),
  last_read_at timestamptz,
  primary key (conversation_id, user_id)
);

create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references auth.users(id),
  body text not null default '',
  message_type text not null default 'text'
    check (message_type in ('text','image','video','file','voice')),
  attachment_path text,
  reply_to uuid references public.messages(id) on delete set null,
  edited_at timestamptz,
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  check (char_length(body) <= 10000)
);

create index if not exists messages_conversation_created_idx
  on public.messages (conversation_id, created_at desc);
create index if not exists conversation_members_user_idx
  on public.conversation_members (user_id, conversation_id);

-- Signup is rejected unless the user supplies a valid invitation code in
-- auth.signUp options.data.invite_code. This runs inside the Auth transaction.
create or replace function public.handle_invited_user_signup()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  supplied_code text;
  matching_invite uuid;
  current_members integer;
  allowed_members integer;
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

  -- Lock the single settings row so simultaneous signups cannot exceed the cap.
  select max_users into allowed_members from public.app_settings where id = true for update;
  select count(*) into current_members from public.profiles;

  if current_members >= coalesce(allowed_members, 20) then
    raise exception 'Own Connect has reached its member limit.';
  end if;

  update public.invite_codes set uses = uses + 1 where id = matching_invite;

  insert into public.profiles (id, display_name)
  values (new.id, coalesce(new.raw_user_meta_data ->> 'display_name', ''));

  return new;
end;
$$;

drop trigger if exists own_connect_invited_signup on auth.users;
create trigger own_connect_invited_signup
  after insert on auth.users
  for each row execute function public.handle_invited_user_signup();

create or replace function public.is_conversation_member(target_conversation uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.conversation_members
    where conversation_id = target_conversation and user_id = (select auth.uid())
  );
$$;

alter table public.app_settings enable row level security;
alter table public.invite_codes enable row level security;
alter table public.profiles enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;

-- App users may see profiles, but may only change their own non-admin fields.
create policy "Profiles visible to authenticated members"
  on public.profiles for select to authenticated using (true);
-- Prevent clients from promoting themselves or removing the admin flag.
create or replace function public.keep_profile_admin_flag()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  new.is_admin := old.is_admin;
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists preserve_profile_admin_flag on public.profiles;
create trigger preserve_profile_admin_flag
  before update on public.profiles
  for each row execute function public.keep_profile_admin_flag();

create policy "Users update own profile"
  on public.profiles for update to authenticated
  using (id = (select auth.uid()))
  with check (id = (select auth.uid()));

create policy "Members see conversations they belong to"
  on public.conversations for select to authenticated
  using (public.is_conversation_member(id));
create policy "Authenticated users create conversations"
  on public.conversations for insert to authenticated
  with check (created_by = (select auth.uid()));
create policy "Conversation owner updates conversation"
  on public.conversations for update to authenticated
  using (created_by = (select auth.uid()))
  with check (created_by = (select auth.uid()));

create policy "Members see conversation membership"
  on public.conversation_members for select to authenticated
  using (public.is_conversation_member(conversation_id));
create policy "Users may add themselves as first member"
  on public.conversation_members for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.conversations c
      where c.id = conversation_id and c.created_by = (select auth.uid())
    )
  );

create policy "Members read messages"
  on public.messages for select to authenticated
  using (public.is_conversation_member(conversation_id));
create policy "Members send messages as themselves"
  on public.messages for insert to authenticated
  with check (
    sender_id = (select auth.uid())
    and public.is_conversation_member(conversation_id)
    and (body <> '' or attachment_path is not null)
  );
create policy "Senders edit own messages"
  on public.messages for update to authenticated
  using (sender_id = (select auth.uid()))
  with check (sender_id = (select auth.uid()) and public.is_conversation_member(conversation_id));
create policy "Senders delete own messages"
  on public.messages for delete to authenticated
  using (sender_id = (select auth.uid()));

-- No client-side access to invitation hashes or global settings.
-- Manage these through the Supabase SQL Editor until a protected admin API exists.
