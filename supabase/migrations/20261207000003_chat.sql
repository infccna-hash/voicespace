-- Voice chat: 1:1 and groups of up to 10. A member whose `accepted` is false sees the
-- conversation as a message request. Someone who follows the sender is auto-accepted.

create table public.conversations (
  id          uuid primary key default gen_random_uuid(),
  is_group    boolean not null default false,
  title       text check (char_length(title) <= 60),
  created_by  uuid references public.profiles (id) on delete set null,
  created_at  timestamptz not null default now()
);
alter table public.conversations enable row level security;

create table public.conversation_members (
  conversation_id  uuid not null references public.conversations (id) on delete cascade,
  user_id          uuid not null references public.profiles (id) on delete cascade,
  accepted         boolean not null default false,
  last_read_at     timestamptz,
  joined_at        timestamptz not null default now(),
  primary key (conversation_id, user_id)
);
create index conversation_members_user_idx on public.conversation_members (user_id);
alter table public.conversation_members enable row level security;

create table public.messages (
  id               uuid primary key default gen_random_uuid(),
  conversation_id  uuid not null references public.conversations (id) on delete cascade,
  sender_id        uuid not null references public.profiles (id) on delete cascade,
  audio_path       text not null,
  duration_ms      integer not null check (duration_ms between 300 and 60000),
  waveform         jsonb not null default '[]',
  envelope         jsonb,
  effect           text,
  visual_style     text not null default 'minimal',
  visual_palette   text not null default 'default',
  played_by        jsonb not null default '{}',   -- { "<user uuid>": "<timestamp>" }
  created_at       timestamptz not null default now()
);
create index messages_conversation_idx on public.messages (conversation_id, created_at desc);
alter table public.messages enable row level security;

create function public.is_conversation_member(cid uuid)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.conversation_members
                 where conversation_id = cid and user_id = auth.uid());
$$;

create policy "members see conversation" on public.conversations for select to authenticated
  using (public.is_conversation_member(id));
create policy "members rename group" on public.conversations for update to authenticated
  using (is_group and public.is_conversation_member(id))
  with check (is_group and public.is_conversation_member(id));
revoke update on public.conversations from authenticated, anon;
grant update (title) on public.conversations to authenticated;
revoke insert, delete on public.conversations from authenticated, anon;  -- use start_conversation()

create policy "members see co-members" on public.conversation_members for select to authenticated
  using (public.is_conversation_member(conversation_id));
create policy "update own membership" on public.conversation_members for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());
revoke update on public.conversation_members from authenticated, anon;
grant update (accepted, last_read_at) on public.conversation_members to authenticated;
create policy "leave conversation" on public.conversation_members for delete to authenticated
  using (user_id = auth.uid());
revoke insert on public.conversation_members from authenticated, anon;

create policy "members read messages" on public.messages for select to authenticated
  using (public.is_conversation_member(conversation_id)
         and not public.is_blocked_between(auth.uid(), sender_id));

-- Sending: you must be a member who has accepted the conversation, and nobody in it may
-- have blocked you (for 1:1 that means the other person).
create policy "members send messages" on public.messages for insert to authenticated
  with check (
    sender_id = auth.uid()
    and audio_path like auth.uid()::text || '/%'
    and exists (select 1 from public.conversation_members m
                 where m.conversation_id = messages.conversation_id
                   and m.user_id = auth.uid() and m.accepted)
    and not exists (select 1 from public.conversation_members m
                     where m.conversation_id = messages.conversation_id
                       and public.is_blocked_between(auth.uid(), m.user_id))
  );
create policy "senders delete own messages" on public.messages for delete to authenticated
  using (sender_id = auth.uid());
revoke update on public.messages from authenticated, anon;

-- Start a conversation, or return the existing 1:1 with the same person.
create function public.start_conversation(member_ids uuid[], group_title text default null)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
  me uuid := auth.uid();
  others uuid[];
  cid uuid;
  other uuid;
begin
  if me is null then raise exception 'not authenticated' using errcode = '28000'; end if;
  select array_agg(distinct x) into others
    from unnest(member_ids) x where x is not null and x <> me;
  if others is null or array_length(others, 1) = 0 then
    raise exception 'no recipients' using errcode = '22023';
  end if;
  if array_length(others, 1) > 9 then
    raise exception 'groups are limited to 10 people' using errcode = '22023';
  end if;
  foreach other in array others loop
    if public.is_blocked_between(me, other) then
      raise exception 'cannot message this user' using errcode = '42501';
    end if;
    if not exists (select 1 from public.profiles where id = other and deleted_at is null) then
      raise exception 'unknown user' using errcode = '22023';
    end if;
  end loop;

  if array_length(others, 1) = 1 then
    select c.id into cid from public.conversations c
      join public.conversation_members a on a.conversation_id = c.id and a.user_id = me
      join public.conversation_members b on b.conversation_id = c.id and b.user_id = others[1]
     where not c.is_group limit 1;
    if cid is not null then return cid; end if;
  end if;

  insert into public.conversations (is_group, title, created_by)
  values (array_length(others, 1) > 1, group_title, me) returning id into cid;

  insert into public.conversation_members (conversation_id, user_id, accepted)
  values (cid, me, true);

  -- Auto-accept for recipients who follow the sender; everyone else gets a request.
  insert into public.conversation_members (conversation_id, user_id, accepted)
  select cid, o, exists (select 1 from public.follows f where f.follower_id = o and f.followee_id = me)
    from unnest(others) o;

  return cid;
end $$;

create function public.mark_message_played(mid uuid)
returns void language plpgsql security definer set search_path = '' as $$
begin
  update public.messages m
     set played_by = m.played_by || jsonb_build_object(auth.uid()::text, now())
   where m.id = mid and m.sender_id <> auth.uid()
     and public.is_conversation_member(m.conversation_id);
end $$;

revoke execute on function public.start_conversation(uuid[], text) from public, anon;
revoke execute on function public.mark_message_played(uuid) from public, anon;
grant execute on function public.start_conversation(uuid[], text) to authenticated;
grant execute on function public.mark_message_played(uuid) to authenticated;

-- Realtime delivery for chat
alter publication supabase_realtime add table public.messages;
