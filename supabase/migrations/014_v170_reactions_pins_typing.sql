-- Own Connect v1.7.0: message reactions, pinned messages, and typing presence.
-- Safe to run once after migrations 001-013. Does not modify or delete existing messages.

create table if not exists public.message_reactions (
  message_id uuid not null references public.messages(id) on delete cascade,
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  emoji text not null check (emoji in ('👍','❤️','😂','😮','😢','🔥')),
  created_at timestamptz not null default now(),
  primary key (message_id, user_id, emoji)
);

create index if not exists message_reactions_conversation_idx
  on public.message_reactions (conversation_id, message_id);

alter table public.message_reactions enable row level security;

drop policy if exists "Members read message reactions" on public.message_reactions;
create policy "Members read message reactions"
  on public.message_reactions for select to authenticated
  using (public.is_conversation_member(conversation_id));

drop policy if exists "Members add own message reactions" on public.message_reactions;
create policy "Members add own message reactions"
  on public.message_reactions for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and public.is_conversation_member(conversation_id)
    and exists (
      select 1 from public.messages m
      where m.id = message_reactions.message_id and m.conversation_id = message_reactions.conversation_id
    )
  );

drop policy if exists "Users remove own message reactions" on public.message_reactions;
create policy "Users remove own message reactions"
  on public.message_reactions for delete to authenticated
  using (user_id = (select auth.uid()) and public.is_conversation_member(conversation_id));

create table if not exists public.pinned_messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  message_id uuid not null references public.messages(id) on delete cascade,
  pinned_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now(),
  unique (conversation_id, message_id)
);

create index if not exists pinned_messages_conversation_idx
  on public.pinned_messages (conversation_id, created_at desc);

alter table public.pinned_messages enable row level security;

drop policy if exists "Members read pinned messages" on public.pinned_messages;
create policy "Members read pinned messages"
  on public.pinned_messages for select to authenticated
  using (public.is_conversation_member(conversation_id));

drop policy if exists "Members pin messages" on public.pinned_messages;
create policy "Members pin messages"
  on public.pinned_messages for insert to authenticated
  with check (
    pinned_by = (select auth.uid())
    and public.is_conversation_member(conversation_id)
    and exists (
      select 1 from public.messages m
      where m.id = pinned_messages.message_id and m.conversation_id = pinned_messages.conversation_id
    )
  );

drop policy if exists "Members unpin messages" on public.pinned_messages;
create policy "Members unpin messages"
  on public.pinned_messages for delete to authenticated
  using (public.is_conversation_member(conversation_id));

create table if not exists public.conversation_typing (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  updated_at timestamptz not null default now(),
  primary key (conversation_id, user_id)
);

create index if not exists conversation_typing_updated_idx
  on public.conversation_typing (conversation_id, updated_at desc);

alter table public.conversation_typing enable row level security;

drop policy if exists "Members read conversation typing" on public.conversation_typing;
create policy "Members read conversation typing"
  on public.conversation_typing for select to authenticated
  using (public.is_conversation_member(conversation_id));

drop policy if exists "Users publish own typing status" on public.conversation_typing;
create policy "Users publish own typing status"
  on public.conversation_typing for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and public.is_conversation_member(conversation_id)
  );

drop policy if exists "Users update own typing status" on public.conversation_typing;
create policy "Users update own typing status"
  on public.conversation_typing for update to authenticated
  using (user_id = (select auth.uid()) and public.is_conversation_member(conversation_id))
  with check (user_id = (select auth.uid()) and public.is_conversation_member(conversation_id));

drop policy if exists "Users clear own typing status" on public.conversation_typing;
create policy "Users clear own typing status"
  on public.conversation_typing for delete to authenticated
  using (user_id = (select auth.uid()) and public.is_conversation_member(conversation_id));

grant select, insert, delete on public.message_reactions to authenticated;
grant select, insert, delete on public.pinned_messages to authenticated;
grant select, insert, update, delete on public.conversation_typing to authenticated;
