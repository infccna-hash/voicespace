-- ===== supabase/migrations/20261207000001_core.sql
-- VoiceSpace core schema: profiles, communities, membership, follows, blocks, reports.
-- Every table has Row Level Security enabled. Privileged changes go through
-- SECURITY DEFINER functions that check auth.uid() themselves.

create extension if not exists citext;
create extension if not exists vector;

-- ─────────────────────────────────────────────────────────────── profiles
create table public.profiles (
  id                    uuid primary key references auth.users (id) on delete cascade,
  handle                citext unique
                        check (handle ~ '^[a-z0-9_]{3,20}$'),
  avatar_url            text,
  bio                   text check (char_length(bio) <= 160),
  -- True once the user passed the 13+ age gate. The birth date itself is never stored.
  birth_year_verified   boolean not null default false,
  onboarding_completed  boolean not null default false,
  created_at            timestamptz not null default now(),
  deleted_at            timestamptz
);

alter table public.profiles enable row level security;

-- Pseudonymous public profile: anyone signed in can read handle/avatar/bio.
create policy "profiles readable by signed-in users"
  on public.profiles for select to authenticated
  using (deleted_at is null or id = auth.uid());

create policy "users update own profile"
  on public.profiles for update to authenticated
  using (id = auth.uid()) with check (id = auth.uid());

-- Only these columns are client-editable; the age flag and timestamps are not.
revoke update on public.profiles from authenticated, anon;
grant update (handle, avatar_url, bio, onboarding_completed) on public.profiles to authenticated;
revoke insert, delete on public.profiles from authenticated, anon;

-- A profile row is created automatically for every new auth user.
create function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  insert into public.profiles (id) values (new.id);
  return new;
end $$;

create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- Age gate. The client sends the birth date once; we check it and keep only the boolean.
-- Under-13s get an error and nothing is written.
create function public.confirm_age(birth_date date)
returns void language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then
    raise exception 'not authenticated' using errcode = '28000';
  end if;
  if birth_date > (current_date - interval '13 years')::date then
    raise exception 'age_requirement_not_met' using errcode = 'P0001';
  end if;
  update public.profiles set birth_year_verified = true where id = auth.uid();
end $$;

revoke execute on function public.confirm_age(date) from public, anon;
grant execute on function public.confirm_age(date) to authenticated;

-- ──────────────────────────────────────────────────────────── communities
create table public.communities (
  id            uuid primary key default gen_random_uuid(),
  name          citext not null unique
                check (char_length(name) between 3 and 40 and name ~ '^[A-Za-z0-9][A-Za-z0-9 _&''-]*$'),
  description   text not null default '' check (char_length(description) <= 500),
  category      text not null check (category in (
                  'music','comedy','tech','gaming','sports','news','science','books',
                  'film_tv','wellbeing','relationships','learning','business','art',
                  'food','travel','faith','local','other')),
  icon_url      text,
  owner_id      uuid references public.profiles (id) on delete set null,
  member_count  integer not null default 0,
  created_at    timestamptz not null default now()
);

create index communities_category_idx on public.communities (category, member_count desc);
create index communities_name_trgm_idx on public.communities using btree (lower(name::text) text_pattern_ops);

alter table public.communities enable row level security;

create table public.community_members (
  community_id  uuid not null references public.communities (id) on delete cascade,
  user_id       uuid not null references public.profiles (id) on delete cascade,
  role          text not null default 'member' check (role in ('member','moderator','owner')),
  banned        boolean not null default false,
  joined_at     timestamptz not null default now(),
  primary key (community_id, user_id)
);

create index community_members_user_idx on public.community_members (user_id);
alter table public.community_members enable row level security;

-- Helpers used by policies. SECURITY DEFINER so they can read community_members
-- without recursing into its own RLS policies.
create function public.is_community_member(cid uuid)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.community_members
                 where community_id = cid and user_id = auth.uid() and not banned);
$$;

create function public.is_community_banned(cid uuid)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.community_members
                 where community_id = cid and user_id = auth.uid() and banned);
$$;

create function public.is_community_mod(cid uuid)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.community_members
                 where community_id = cid and user_id = auth.uid()
                   and role in ('moderator','owner') and not banned);
$$;

-- communities policies
create policy "communities readable by signed-in users"
  on public.communities for select to authenticated using (true);

create policy "signed-in users create communities they own"
  on public.communities for insert to authenticated
  with check (owner_id = auth.uid());

create policy "moderators edit community"
  on public.communities for update to authenticated
  using (public.is_community_mod(id)) with check (public.is_community_mod(id));

revoke update on public.communities from authenticated, anon;
grant update (description, icon_url, category) on public.communities to authenticated;

create policy "owner deletes community"
  on public.communities for delete to authenticated using (owner_id = auth.uid());

-- The creator becomes owner automatically.
create function public.add_community_owner()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.owner_id is not null then
    insert into public.community_members (community_id, user_id, role)
    values (new.id, new.owner_id, 'owner');
  end if;
  return new;
end $$;

create trigger on_community_created
  after insert on public.communities
  for each row execute function public.add_community_owner();

-- member_count excludes banned rows.
create function public.refresh_member_count()
returns trigger language plpgsql security definer set search_path = '' as $$
declare cid uuid := coalesce(new.community_id, old.community_id);
begin
  update public.communities
     set member_count = (select count(*) from public.community_members
                         where community_id = cid and not banned)
   where id = cid;
  return null;
end $$;

create trigger community_members_count
  after insert or update of banned or delete on public.community_members
  for each row execute function public.refresh_member_count();

-- When an owner deletes their account, hand the community to the longest-serving moderator,
-- or failing that the longest-standing member.
create function public.reassign_community_owner()
returns trigger language plpgsql security definer set search_path = '' as $$
declare heir uuid;
begin
  if new.owner_id is null and old.owner_id is not null then
    select user_id into heir from public.community_members
     where community_id = new.id and not banned and user_id <> old.owner_id
     order by (role = 'moderator') desc, joined_at asc limit 1;
    if heir is not null then
      new.owner_id := heir;
      update public.community_members set role = 'owner'
       where community_id = new.id and user_id = heir;
    end if;
  end if;
  return new;
end $$;

create trigger on_community_owner_removed
  before update of owner_id on public.communities
  for each row execute function public.reassign_community_owner();

-- community_members policies
create policy "memberships readable by signed-in users"
  on public.community_members for select to authenticated using (true);

create policy "users join communities as plain members"
  on public.community_members for insert to authenticated
  with check (user_id = auth.uid() and role = 'member' and not banned);

-- Leaving: you can delete your own row unless you are banned (the ban must stick) or the owner.
create policy "users leave communities"
  on public.community_members for delete to authenticated
  using (user_id = auth.uid() and not banned and role <> 'owner');

-- Moderators remove (kick) non-owner members.
create policy "moderators remove members"
  on public.community_members for delete to authenticated
  using (public.is_community_mod(community_id) and role = 'member');

revoke update on public.community_members from authenticated, anon;

-- Ban / unban. Moderators can ban members; only the owner can ban moderators.
create function public.set_member_banned(cid uuid, target uuid, is_banned boolean)
returns void language plpgsql security definer set search_path = '' as $$
declare my_role text; their_role text;
begin
  select role into my_role from public.community_members
   where community_id = cid and user_id = auth.uid() and not banned;
  if my_role is null or my_role = 'member' then
    raise exception 'not a moderator' using errcode = '42501';
  end if;
  select role into their_role from public.community_members
   where community_id = cid and user_id = target;
  if their_role = 'owner' or (their_role = 'moderator' and my_role <> 'owner') then
    raise exception 'insufficient role' using errcode = '42501';
  end if;
  insert into public.community_members (community_id, user_id, role, banned)
  values (cid, target, 'member', is_banned)
  on conflict (community_id, user_id)
  do update set banned = excluded.banned,
                role = case when excluded.banned then 'member' else public.community_members.role end;
end $$;

-- Promote / demote moderators (owner only).
create function public.set_member_role(cid uuid, target uuid, new_role text)
returns void language plpgsql security definer set search_path = '' as $$
begin
  if new_role not in ('member','moderator') then
    raise exception 'invalid role' using errcode = '22023';
  end if;
  if not exists (select 1 from public.community_members
                 where community_id = cid and user_id = auth.uid() and role = 'owner') then
    raise exception 'owner only' using errcode = '42501';
  end if;
  update public.community_members set role = new_role
   where community_id = cid and user_id = target and role <> 'owner' and not banned;
end $$;

revoke execute on function public.set_member_banned(uuid, uuid, boolean) from public, anon;
revoke execute on function public.set_member_role(uuid, uuid, text) from public, anon;
grant execute on function public.set_member_banned(uuid, uuid, boolean) to authenticated;
grant execute on function public.set_member_role(uuid, uuid, text) to authenticated;

-- ──────────────────────────────────────────────────────────────── follows
create table public.follows (
  follower_id  uuid not null references public.profiles (id) on delete cascade,
  followee_id  uuid not null references public.profiles (id) on delete cascade,
  created_at   timestamptz not null default now(),
  primary key (follower_id, followee_id),
  check (follower_id <> followee_id)
);
create index follows_followee_idx on public.follows (followee_id);
alter table public.follows enable row level security;

create policy "follows readable" on public.follows for select to authenticated using (true);
create policy "follow as yourself" on public.follows for insert to authenticated
  with check (follower_id = auth.uid());
create policy "unfollow as yourself" on public.follows for delete to authenticated
  using (follower_id = auth.uid());

-- ───────────────────────────────────────────────────────────────── blocks
create table public.blocks (
  blocker_id  uuid not null references public.profiles (id) on delete cascade,
  blocked_id  uuid not null references public.profiles (id) on delete cascade,
  created_at  timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  check (blocker_id <> blocked_id)
);
create index blocks_blocked_idx on public.blocks (blocked_id);
alter table public.blocks enable row level security;

create policy "see own blocks" on public.blocks for select to authenticated
  using (blocker_id = auth.uid());
create policy "block as yourself" on public.blocks for insert to authenticated
  with check (blocker_id = auth.uid());
create policy "unblock as yourself" on public.blocks for delete to authenticated
  using (blocker_id = auth.uid());

-- Blocking also removes follows in both directions.
create function public.on_block_remove_follows()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  delete from public.follows
   where (follower_id = new.blocker_id and followee_id = new.blocked_id)
      or (follower_id = new.blocked_id and followee_id = new.blocker_id);
  return new;
end $$;

create trigger on_block_created
  after insert on public.blocks
  for each row execute function public.on_block_remove_follows();

-- True if either user has blocked the other.
create function public.is_blocked_between(a uuid, b uuid)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.blocks
                 where (blocker_id = a and blocked_id = b) or (blocker_id = b and blocked_id = a));
$$;

-- ──────────────────────────────────────────────────────────────── reports
create table public.reports (
  id           uuid primary key default gen_random_uuid(),
  reporter_id  uuid references public.profiles (id) on delete set null,
  target_type  text not null check (target_type in ('post','comment','message','user','community')),
  target_id    uuid not null,
  reason       text not null check (reason in (
                 'spam','harassment','hate','sexual','violence','self_harm',
                 'child_safety','illegal','misinformation','impersonation','other')),
  details      text check (char_length(details) <= 500),
  status       text not null default 'open' check (status in ('open','reviewing','actioned','dismissed')),
  created_at   timestamptz not null default now()
);
create index reports_target_idx on public.reports (target_type, target_id);
create index reports_status_idx on public.reports (status, created_at);
alter table public.reports enable row level security;

create policy "file reports as yourself" on public.reports for insert to authenticated
  with check (reporter_id = auth.uid() and status = 'open');
create policy "see own reports" on public.reports for select to authenticated
  using (reporter_id = auth.uid());

-- ===== supabase/migrations/20261207000002_content.sql
-- Posts, comments, reactions and the recommendation tables.
-- Embedding size 384 matches gte-small, which Supabase Edge Functions can run natively.

create table public.posts (
  id                 uuid primary key default gen_random_uuid(),
  community_id       uuid not null references public.communities (id) on delete cascade,
  author_id          uuid not null references public.profiles (id) on delete cascade,
  title              text check (char_length(title) <= 80),
  audio_path         text not null,
  duration_ms        integer not null check (duration_ms between 500 and 120000),
  waveform           jsonb not null default '[]',
  envelope           jsonb,
  effect             text,
  visual_style       text not null default 'minimal' check (visual_style in (
                       'bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal')),
  visual_palette     text not null default 'default',
  transcript         text,
  topics             text[] not null default '{}',
  embedding          vector(384),
  moderation_status  text not null default 'pending'
                     check (moderation_status in ('pending','ok','hidden','removed')),
  created_at         timestamptz not null default now()
);

create index posts_community_new_idx on public.posts (community_id, created_at desc);
create index posts_author_idx on public.posts (author_id, created_at desc);
create index posts_ok_recent_idx on public.posts (created_at desc) where moderation_status = 'ok';
create index posts_embedding_idx on public.posts using hnsw (embedding vector_cosine_ops);
alter table public.posts enable row level security;

-- Visible: approved posts not by someone you blocked or who blocked you, in a community
-- you are not banned from. Authors always see their own; moderators see everything in
-- their community.
create policy "posts visible to readers"
  on public.posts for select to authenticated
  using (
    author_id = auth.uid()
    or public.is_community_mod(community_id)
    or (moderation_status = 'ok'
        and not public.is_blocked_between(auth.uid(), author_id)
        and not public.is_community_banned(community_id))
  );

-- Members post into their communities, under their own uid folder, pending moderation.
create policy "members create posts"
  on public.posts for insert to authenticated
  with check (
    author_id = auth.uid()
    and public.is_community_member(community_id)
    and moderation_status = 'pending'
    and audio_path like auth.uid()::text || '/%'
  );

create policy "authors delete own posts"
  on public.posts for delete to authenticated using (author_id = auth.uid());

-- Clients can only change the title. Moderation goes through moderate_post().
revoke update on public.posts from authenticated, anon;
grant update (title) on public.posts to authenticated;
create policy "authors edit title" on public.posts for update to authenticated
  using (author_id = auth.uid()) with check (author_id = auth.uid());

-- Server-side fields (transcript, embedding, moderation) are written by Edge Functions
-- with the service role, which bypasses RLS.

create table public.comments (
  id                 uuid primary key default gen_random_uuid(),
  post_id            uuid not null references public.posts (id) on delete cascade,
  parent_id          uuid references public.comments (id) on delete cascade,
  author_id          uuid not null references public.profiles (id) on delete cascade,
  audio_path         text not null,
  duration_ms        integer not null check (duration_ms between 500 and 60000),
  waveform           jsonb not null default '[]',
  envelope           jsonb,
  effect             text,
  visual_style       text not null default 'minimal',
  visual_palette     text not null default 'default',
  transcript         text,
  moderation_status  text not null default 'pending'
                     check (moderation_status in ('pending','ok','hidden','removed')),
  created_at         timestamptz not null default now()
);
create index comments_post_idx on public.comments (post_id, created_at);
alter table public.comments enable row level security;

-- Threads are one level deep: a reply's parent must be a top-level comment on the same post.
create function public.check_comment_depth()
returns trigger language plpgsql set search_path = '' as $$
begin
  if new.parent_id is not null and not exists (
       select 1 from public.comments
        where id = new.parent_id and post_id = new.post_id and parent_id is null) then
    raise exception 'replies must target a top-level comment on the same post' using errcode = '23514';
  end if;
  return new;
end $$;
create trigger comments_depth before insert on public.comments
  for each row execute function public.check_comment_depth();

create function public.post_community(pid uuid)
returns uuid language sql stable security definer set search_path = '' as $$
  select community_id from public.posts where id = pid;
$$;

create policy "comments visible to readers"
  on public.comments for select to authenticated
  using (
    author_id = auth.uid()
    or public.is_community_mod(public.post_community(post_id))
    or (moderation_status = 'ok'
        and not public.is_blocked_between(auth.uid(), author_id)
        and exists (select 1 from public.posts p where p.id = post_id))  -- inherits post visibility
  );

create policy "users comment on visible posts"
  on public.comments for insert to authenticated
  with check (
    author_id = auth.uid()
    and moderation_status = 'pending'
    and audio_path like auth.uid()::text || '/%'
    and exists (select 1 from public.posts p
                 where p.id = post_id and p.moderation_status = 'ok'
                   and not public.is_blocked_between(auth.uid(), p.author_id))
    and not public.is_community_banned(public.post_community(post_id))
  );

create policy "authors delete own comments"
  on public.comments for delete to authenticated using (author_id = auth.uid());
revoke update on public.comments from authenticated, anon;

-- Moderator removal of posts / comments in their community.
create function public.moderate_content(target_type text, target uuid, new_status text)
returns void language plpgsql security definer set search_path = '' as $$
declare cid uuid;
begin
  if new_status not in ('ok','hidden','removed') then
    raise exception 'invalid status' using errcode = '22023';
  end if;
  if target_type = 'post' then
    select community_id into cid from public.posts where id = target;
  elsif target_type = 'comment' then
    select p.community_id into cid from public.comments c join public.posts p on p.id = c.post_id
     where c.id = target;
  else
    raise exception 'invalid target type' using errcode = '22023';
  end if;
  if cid is null or not public.is_community_mod(cid) then
    raise exception 'not a moderator' using errcode = '42501';
  end if;
  if target_type = 'post' then
    update public.posts set moderation_status = new_status where id = target;
  else
    update public.comments set moderation_status = new_status where id = target;
  end if;
end $$;
revoke execute on function public.moderate_content(text, uuid, text) from public, anon;
grant execute on function public.moderate_content(text, uuid, text) to authenticated;

-- ───────────────────────────────────────────────────────────── reactions
create table public.reactions (
  post_id     uuid not null references public.posts (id) on delete cascade,
  user_id     uuid not null references public.profiles (id) on delete cascade,
  type        text not null check (type in ('applause','laugh','wow','agree','heart','fire')),
  created_at  timestamptz not null default now(),
  primary key (post_id, user_id)
);
alter table public.reactions enable row level security;

create policy "reactions on visible posts readable" on public.reactions for select to authenticated
  using (exists (select 1 from public.posts p where p.id = post_id));
create policy "react as yourself" on public.reactions for insert to authenticated
  with check (user_id = auth.uid()
              and exists (select 1 from public.posts p where p.id = post_id and p.moderation_status = 'ok'));
create policy "change own reaction" on public.reactions for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "remove own reaction" on public.reactions for delete to authenticated
  using (user_id = auth.uid());

-- ─────────────────────────────────────────────────── recommendation data
create table public.interactions (
  id          bigint generated always as identity primary key,
  user_id     uuid not null references public.profiles (id) on delete cascade,
  post_id     uuid not null references public.posts (id) on delete cascade,
  event       text not null check (event in (
                'view','listen','finish','skip','replay','react','comment','share','not_interested','show_less')),
  listen_ms   integer check (listen_ms >= 0),
  created_at  timestamptz not null default now()
);
create index interactions_user_idx on public.interactions (user_id, created_at desc);
create index interactions_post_idx on public.interactions (post_id, event);
alter table public.interactions enable row level security;

create policy "log own interactions" on public.interactions for insert to authenticated
  with check (user_id = auth.uid());
create policy "read own interactions" on public.interactions for select to authenticated
  using (user_id = auth.uid());

create table public.user_interests (
  user_id          uuid primary key references public.profiles (id) on delete cascade,
  interest_vector  vector(384),
  updated_at       timestamptz not null default now()
);
alter table public.user_interests enable row level security;
create policy "read own interests" on public.user_interests for select to authenticated
  using (user_id = auth.uid());
-- "Reset my recommendations"
create policy "delete own interests" on public.user_interests for delete to authenticated
  using (user_id = auth.uid());

create table public.user_feed_prefs (
  user_id              uuid primary key references public.profiles (id) on delete cascade,
  personalised         boolean not null default true,
  muted_community_ids  uuid[] not null default '{}'
);
alter table public.user_feed_prefs enable row level security;
create policy "manage own feed prefs" on public.user_feed_prefs for all to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());

create table public.post_stats (
  post_id     uuid primary key references public.posts (id) on delete cascade,
  views       integer not null default 0,
  finishes    integer not null default 0,
  skips       integer not null default 0,
  reactions   integer not null default 0,
  comments    integer not null default 0,
  score       double precision not null default 0,
  updated_at  timestamptz not null default now()
);
alter table public.post_stats enable row level security;
create policy "stats of visible posts readable" on public.post_stats for select to authenticated
  using (exists (select 1 from public.posts p where p.id = post_id));

create function public.create_post_stats()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  insert into public.post_stats (post_id) values (new.id);
  return new;
end $$;
create trigger on_post_created after insert on public.posts
  for each row execute function public.create_post_stats();

create function public.bump_reaction_count()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update public.post_stats
     set reactions = reactions + case when tg_op = 'INSERT' then 1 else -1 end,
         updated_at = now()
   where post_id = coalesce(new.post_id, old.post_id);
  return null;
end $$;
create trigger reactions_count after insert or delete on public.reactions
  for each row execute function public.bump_reaction_count();

create function public.bump_comment_count()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update public.post_stats
     set comments = comments + case when tg_op = 'INSERT' then 1 else -1 end,
         updated_at = now()
   where post_id = coalesce(new.post_id, old.post_id);
  return null;
end $$;
create trigger comments_count after insert or delete on public.comments
  for each row execute function public.bump_comment_count();

-- ===== supabase/migrations/20261207000003_chat.sql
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

-- ===== supabase/migrations/20261207000004_storage.sql
-- Storage. Every object lives under "<uploader uid>/..." so account deletion can find it.
-- Audio buckets are private: reading needs a signed URL, and creating one requires the
-- SELECT policy below, which defers to the RLS on posts / comments / messages.
-- Avatars and community icons are public images.

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
  ('post-audio',      'post-audio',      false, 5242880, array['audio/mp4','audio/m4a','audio/aac']),
  ('comment-audio',   'comment-audio',   false, 2621440, array['audio/mp4','audio/m4a','audio/aac']),
  ('message-audio',   'message-audio',   false, 2621440, array['audio/mp4','audio/m4a','audio/aac']),
  ('avatars',         'avatars',         true,  1048576, array['image/jpeg','image/png','image/webp']),
  ('community-icons', 'community-icons', true,  1048576, array['image/jpeg','image/png','image/webp'])
on conflict (id) do nothing;

-- Uploads: only into your own folder.
create policy "upload to own folder"
  on storage.objects for insert to authenticated
  with check (
    bucket_id in ('post-audio','comment-audio','message-audio','avatars','community-icons')
    and (storage.foldername(name))[1] = auth.uid()::text
  );

create policy "replace own files"
  on storage.objects for update to authenticated
  using (bucket_id in ('avatars','community-icons') and (storage.foldername(name))[1] = auth.uid()::text);

create policy "delete own files"
  on storage.objects for delete to authenticated
  using ((storage.foldername(name))[1] = auth.uid()::text);

-- Reads.
create policy "read own audio"
  on storage.objects for select to authenticated
  using (bucket_id in ('post-audio','comment-audio','message-audio')
         and (storage.foldername(name))[1] = auth.uid()::text);

create policy "read audio of visible posts"
  on storage.objects for select to authenticated
  using (bucket_id = 'post-audio'
         and exists (select 1 from public.posts p where p.audio_path = objects.name));

create policy "read audio of visible comments"
  on storage.objects for select to authenticated
  using (bucket_id = 'comment-audio'
         and exists (select 1 from public.comments c where c.audio_path = objects.name));

create policy "read audio of own conversations"
  on storage.objects for select to authenticated
  using (bucket_id = 'message-audio'
         and exists (select 1 from public.messages m where m.audio_path = objects.name));

create index if not exists posts_audio_path_idx on public.posts (audio_path);
create index if not exists comments_audio_path_idx on public.comments (audio_path);
create index if not exists messages_audio_path_idx on public.messages (audio_path);

-- ===== supabase/migrations/20261207000005_remove_abandoned_communities.sql
-- When an owner deletes their account and nobody is left to inherit the community
-- (see reassign_community_owner), delete the community instead of leaving it ownerless.
-- Starter communities are never touched: they never had an owner, so old.owner_id is null.
create function public.remove_abandoned_community()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.owner_id is null and old.owner_id is not null then
    delete from public.communities where id = new.id;
  end if;
  return null;
end $$;

-- AFTER, so the BEFORE trigger has already had its chance to pick an heir.
create trigger on_community_abandoned
  after update of owner_id on public.communities
  for each row execute function public.remove_abandoned_community();

-- One-off clean-up of communities abandoned before this migration: no owner and no members.
-- Starter communities are kept even when empty, because they have no owner by design;
-- the abandoned ones are the empty, ownerless communities that are not in seed.sql.
delete from public.communities c
 where c.owner_id is null
   and not exists (select 1 from public.community_members m where m.community_id = c.id)
   and c.name not in (
     'Late Night Thoughts', 'Shower Thoughts', 'Indie Music', 'Bedroom Producers',
     'Stand-up Practice', 'Tech Talk', 'Indie Devs', 'Retro Gaming', 'Premier League',
     'NFL Sundays', 'Book Club', 'Film Buffs', 'Space & Astronomy', 'Mental Health Check-in',
     'Language Exchange', 'Side Hustles', 'Home Cooking', 'Travel Stories', 'New York', 'London'
   );

-- ===== supabase/migrations/20261207000006_feeds.sql
-- Phase 2: feeds, plus a temporary auto-approval of new posts and comments.

-- ─────────────────────────────────────────────── TEMPORARY: auto-approve (remove in phase 7)
-- New posts must be inserted as 'pending' (see the insert policy), and only 'ok' posts are
-- shown to other people. Until the moderation pipeline exists (phase 7), approve them right
-- after insert so the app can be tested. This is acceptable only while the app is private.
-- Phase 7 drops these two triggers and the function:
--   drop trigger posts_auto_approve on public.posts;
--   drop trigger comments_auto_approve on public.comments;
--   drop function public.auto_approve_content();
create function public.auto_approve_content()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  -- AFTER insert, because the insert policy's WITH CHECK sees the row after BEFORE triggers.
  execute format('update public.%I set moderation_status = %L where id = $1 and moderation_status = %L',
                 tg_table_name, 'ok', 'pending') using new.id;
  return null;
end $$;

create trigger posts_auto_approve after insert on public.posts
  for each row execute function public.auto_approve_content();
create trigger comments_auto_approve after insert on public.comments
  for each row execute function public.auto_approve_content();

-- ─────────────────────────────────────────────────────────────────────────── feeds
-- post_feed is a post plus what a feed card shows: author handle and avatar, community name
-- and icon, reaction and comment counts. It is SECURITY INVOKER, so the RLS policies on
-- posts, profiles and communities still decide what each caller can see.
create view public.post_feed with (security_invoker = true) as
select p.id, p.community_id, p.author_id, p.title, p.audio_path, p.duration_ms, p.waveform,
       p.moderation_status, p.created_at,
       a.handle::text     as author_handle,
       a.avatar_url       as author_avatar_url,
       c.name::text       as community_name,
       c.icon_url         as community_icon_url,
       coalesce(s.reactions, 0) as reactions,
       coalesce(s.comments, 0)  as comments
  from public.posts p
  join public.communities c on c.id = p.community_id
  left join public.profiles a on a.id = p.author_id
  left join public.post_stats s on s.post_id = p.id;

grant select on public.post_feed to authenticated;
revoke all on public.post_feed from anon;

-- The feed functions run as the caller too, and page with limit/offset (capped at 50).

-- One community. sort: 'new' (newest first) or 'top' (most reactions + comments, last 30 days).
create function public.community_posts(cid uuid, sort text default 'new', lim int default 20, off int default 0)
returns setof public.post_feed language sql stable security invoker set search_path = '' as $$
  select f.* from public.post_feed f
   where f.community_id = cid
     and (sort <> 'top' or f.created_at > now() - interval '30 days')
   order by case when sort = 'top' then f.reactions + f.comments end desc nulls last, f.created_at desc, f.id
   limit least(greatest(lim, 1), 50) offset greatest(off, 0)
$$;

-- Every community the caller has joined (and is not banned from).
create function public.my_communities_posts(sort text default 'new', lim int default 20, off int default 0)
returns setof public.post_feed language sql stable security invoker set search_path = '' as $$
  select f.* from public.post_feed f
    join public.community_members m
      on m.community_id = f.community_id and m.user_id = auth.uid() and not m.banned
   where (sort <> 'top' or f.created_at > now() - interval '30 days')
   order by case when sort = 'top' then f.reactions + f.comments end desc nulls last, f.created_at desc, f.id
   limit least(greatest(lim, 1), 50) offset greatest(off, 0)
$$;

-- People the caller follows, newest first.
create function public.following_posts(lim int default 20, off int default 0)
returns setof public.post_feed language sql stable security invoker set search_path = '' as $$
  select f.* from public.post_feed f
    join public.follows w on w.followee_id = f.author_id and w.follower_id = auth.uid()
   order by f.created_at desc, f.id
   limit least(greatest(lim, 1), 50) offset greatest(off, 0)
$$;

grant execute on function public.community_posts(uuid, text, int, int) to authenticated;
grant execute on function public.my_communities_posts(text, int, int) to authenticated;
grant execute on function public.following_posts(int, int) to authenticated;
revoke execute on function public.community_posts(uuid, text, int, int) from anon, public;
revoke execute on function public.my_communities_posts(text, int, int) from anon, public;
revoke execute on function public.following_posts(int, int) from anon, public;

-- ===== supabase/migrations/20261207000007_effects.sql
-- Phase 3: voice effects and playback visuals.

-- Only known effect and palette keys can be stored (they match the app's enums).
alter table public.posts
  add constraint posts_effect_check check (effect is null or effect in (
    'none','deep','high','robot','echo','radio','telephone','anonymous')),
  add constraint posts_visual_palette_check check (visual_palette in (
    'default','sunset','ocean','forest','neon','mono','candy','ember'));

alter table public.comments
  add constraint comments_effect_check check (effect is null or effect in (
    'none','deep','high','robot','echo','radio','telephone','anonymous')),
  add constraint comments_visual_style_check check (visual_style in (
    'bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal')),
  add constraint comments_visual_palette_check check (visual_palette in (
    'default','sunset','ocean','forest','neon','mono','candy','ember'));

-- The envelope drives the visuals: keep it a JSON object of reasonable size
-- (2 minutes at 30 fps × 4 series of 0..100 is about 45 KB).
alter table public.posts
  add constraint posts_envelope_check check (
    envelope is null or (jsonb_typeof(envelope) = 'object' and pg_column_size(envelope) < 120000));

-- Feed cards and the player need to know how a post looks and sounds.
create or replace view public.post_feed with (security_invoker = true) as
select p.id, p.community_id, p.author_id, p.title, p.audio_path, p.duration_ms, p.waveform,
       p.moderation_status, p.created_at,
       a.handle::text     as author_handle,
       a.avatar_url       as author_avatar_url,
       c.name::text       as community_name,
       c.icon_url         as community_icon_url,
       coalesce(s.reactions, 0) as reactions,
       coalesce(s.comments, 0)  as comments,
       p.effect,
       p.visual_style,
       p.visual_palette
  from public.posts p
  join public.communities c on c.id = p.community_id
  left join public.profiles a on a.id = p.author_id
  left join public.post_stats s on s.post_id = p.id;

-- ===== supabase/migrations/20261207000008_rift_style.sql
-- The Rift redesign: a new "rift" visual style (the brand portal), now the default.

alter table public.posts drop constraint posts_visual_style_check;
alter table public.posts add constraint posts_visual_style_check check (visual_style in (
  'rift','bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal'));

alter table public.comments drop constraint comments_visual_style_check;
alter table public.comments add constraint comments_visual_style_check check (visual_style in (
  'rift','bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal'));

-- ===== supabase/migrations/20261207000009_for_you.sql
-- Phase 5 (early): the For You algorithm.
--
-- How it works, in short:
--  * Each post carries a "sound fingerprint" (posts.sound_features, 12 numbers around -1..1)
--    measured on the author's phone: energy, brightness, bass, pitch, pace, pauses, music bed,
--    effects, space, sound effects, length, expressiveness.
--  * Listening is logged in public.interactions (finish / skip / listen with listen_ms / replay).
--  * for_you() builds the listener's taste from their last 60 days: the average fingerprint
--    of what they finished, pushed away from what they skipped; plus which communities and
--    people they keep finishing. It scores fresh, unseen posts by taste match, community and
--    author affinity, follows and memberships, freshness, how often others finish them, and a
--    little randomness so people keep discovering new things.

begin;

alter table public.posts add column sound_features vector(12);

-- ── listening events: only for posts you can see; counted once per hour per person and post
drop policy "log own interactions" on public.interactions;
create policy "log own interactions" on public.interactions for insert to authenticated
  with check (user_id = auth.uid() and exists (select 1 from public.posts p where p.id = post_id));

-- "Reset my recommendations" deletes your listening history.
create policy "delete own interactions" on public.interactions for delete to authenticated
  using (user_id = auth.uid());

create function public.count_interaction()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.event not in ('listen', 'finish', 'skip', 'replay') then return null; end if;
  -- Repeat plays within an hour don't inflate a post's numbers.
  if exists (select 1 from public.interactions i
              where i.user_id = new.user_id and i.post_id = new.post_id and i.id <> new.id
                and i.created_at > now() - interval '1 hour') then
    return null;
  end if;
  update public.post_stats
     set views = views + 1,
         finishes = finishes + (new.event = 'finish')::int,
         skips = skips + (new.event = 'skip')::int,
         updated_at = now()
   where post_id = new.post_id;
  return null;
end $$;
create trigger on_interaction_logged after insert on public.interactions
  for each row execute function public.count_interaction();

-- ── For You
-- Runs as the caller, so RLS still decides what they can see (blocks, private posts...).
-- No offset paging: the app passes the ids it already holds in exclude.
create function public.for_you(lim int default 20, exclude uuid[] default '{}')
returns setof public.post_feed language sql stable security invoker set search_path = '' as $$
  with prefs as (
    select coalesce((select personalised from public.user_feed_prefs where user_id = auth.uid()), true) as personalised,
           coalesce((select muted_community_ids from public.user_feed_prefs where user_id = auth.uid()), '{}') as muted
  ),
  hist as (
    select p.community_id, p.author_id, p.sound_features,
           case i.event
             when 'finish' then 1.0
             when 'replay' then 1.2
             when 'react' then 1.5
             when 'comment' then 1.5
             when 'skip' then -0.6
             when 'show_less' then -1.0
             when 'not_interested' then -1.5
             else coalesce(least(i.listen_ms::float / nullif(p.duration_ms, 0), 1.0) - 0.4, 0)
           end as w
      from public.interactions i
      join public.posts p on p.id = i.post_id
     where i.user_id = auth.uid() and i.created_at > now() - interval '60 days'
     order by i.created_at desc
     limit 1000
  ),
  taste as (
    select public.avg(sound_features) filter (where w > 0) as liked,
           public.avg(sound_features) filter (where w < 0) as disliked
      from hist where sound_features is not null
  ),
  comm as (select community_id, sum(w) as s from hist group by community_id),
  ppl as (select author_id, sum(w) as s from hist group by author_id)
  select f.*
    from public.post_feed f
    join public.posts p on p.id = f.id
    left join public.post_stats st on st.post_id = f.id
    left join comm on comm.community_id = f.community_id
    left join ppl on ppl.author_id = f.author_id
    cross join taste
    cross join prefs
   where f.moderation_status = 'ok'
     and f.author_id <> auth.uid()
     and f.created_at > now() - interval '30 days'
     and f.id <> all (exclude)
     and not (f.community_id = any (prefs.muted))
     and not exists (select 1 from public.interactions i where i.user_id = auth.uid() and i.post_id = f.id)
   order by (
       case when prefs.personalised then
           coalesce(nullif(1 - (p.sound_features operator(public.<=>) taste.liked), 'NaN'), 0) * 1.0
         - coalesce(nullif(1 - (p.sound_features operator(public.<=>) taste.disliked), 'NaN'), 0) * 0.4
         + tanh(coalesce(comm.s, 0) / 4) * 1.0
         + tanh(coalesce(ppl.s, 0) / 3) * 0.8
         + case when exists (select 1 from public.follows w
                              where w.follower_id = auth.uid() and w.followee_id = f.author_id) then 0.6 else 0 end
         + case when exists (select 1 from public.community_members m
                              where m.user_id = auth.uid() and m.community_id = f.community_id and not m.banned) then 0.5 else 0 end
       else 0 end
     + exp(-extract(epoch from now() - f.created_at) / 172800.0) * 0.8           -- fresh: halves in ~1.4 days
     + ((coalesce(st.finishes, 0) + 1.0) / (coalesce(st.views, 0) + 2.0) - 0.5) * 0.8  -- others finish it
     + random() * 0.35                                                          -- discovery
   ) desc
   limit least(greatest(lim, 1), 50)
$$;
grant execute on function public.for_you(int, uuid[]) to authenticated;
revoke execute on function public.for_you(int, uuid[]) from anon, public;

-- Forget what you've listened to and start fresh.
create function public.reset_recommendations()
returns void language sql security invoker set search_path = '' as $$
  delete from public.interactions where user_id = auth.uid();
  delete from public.user_interests where user_id = auth.uid();
$$;
grant execute on function public.reset_recommendations() to authenticated;
revoke execute on function public.reset_recommendations() from anon, public;

commit;

-- ===== supabase/migrations/20261208000010_chat_list.sql
-- Chat list: each of my conversations with the other members, the latest message and how
-- many messages I haven't read. Security invoker, so the RLS on messages (blocks) applies.
begin;

create or replace function public.my_conversations()
returns table (
  id uuid, is_group boolean, title text, accepted boolean, members jsonb,
  last_at timestamptz, last_sender uuid, last_duration int, unread int, created_at timestamptz
)
language sql stable security invoker set search_path = '' as $$
  select c.id, c.is_group, c.title, me.accepted,
         (select coalesce(jsonb_agg(jsonb_build_object('id', p.id, 'handle', p.handle, 'avatar_url', p.avatar_url)), '[]'::jsonb)
            from public.conversation_members m join public.profiles p on p.id = m.user_id
           where m.conversation_id = c.id and m.user_id <> auth.uid()),
         lm.created_at, lm.sender_id, lm.duration_ms,
         (select count(*)::int from public.messages x
           where x.conversation_id = c.id and x.sender_id <> auth.uid()
             and x.created_at > coalesce(me.last_read_at, '-infinity'::timestamptz)),
         c.created_at
    from public.conversation_members me
    join public.conversations c on c.id = me.conversation_id
    left join lateral (select x.created_at, x.sender_id, x.duration_ms from public.messages x
                        where x.conversation_id = c.id order by x.created_at desc limit 1) lm on true
   where me.user_id = auth.uid()
   order by coalesce(lm.created_at, c.created_at) desc
   limit 200;
$$;

revoke execute on function public.my_conversations() from public, anon;
grant execute on function public.my_conversations() to authenticated;

commit;

-- ===== supabase/migrations/20261208000011_moderation.sql
-- Moderation queue for community moderators, and automatic hiding of heavily reported content.
begin;

-- Content reported by 3+ different people is hidden until a moderator reviews it.
create or replace function public.auto_hide_reported()
returns trigger language plpgsql security definer set search_path = '' as $$
declare n int;
begin
  if new.target_type not in ('post', 'comment') then return new; end if;
  select count(distinct reporter_id) into n from public.reports
   where target_type = new.target_type and target_id = new.target_id and status in ('open', 'reviewing');
  if n >= 3 then
    if new.target_type = 'post' then
      update public.posts set moderation_status = 'hidden' where id = new.target_id and moderation_status = 'ok';
    else
      update public.comments set moderation_status = 'hidden' where id = new.target_id and moderation_status = 'ok';
    end if;
  end if;
  return new;
end $$;

drop trigger if exists on_report_filed on public.reports;
create trigger on_report_filed after insert on public.reports
  for each row execute function public.auto_hide_reported();

-- Open reports about posts and comments in a community, grouped per item. Moderators only.
create or replace function public.community_reports(cid uuid)
returns table (
  target_type text, target_id uuid, post_id uuid, author_id uuid, author_handle text,
  audio_path text, duration_ms int, title text, moderation_status text,
  reasons text[], details text[], reports int, first_reported timestamptz
)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.is_community_mod(cid) then
    raise exception 'not a moderator' using errcode = '42501';
  end if;
  return query
    with open_reports as (
      select r.target_type, r.target_id, r.reason, r.details, r.created_at, r.reporter_id
        from public.reports r where r.status in ('open', 'reviewing') and r.target_type in ('post', 'comment')
    ), items as (
      select 'post'::text as t, p.id, p.id as pid, p.author_id, p.audio_path, p.duration_ms, p.title, p.moderation_status
        from public.posts p where p.community_id = cid
      union all
      select 'comment', c.id, c.post_id, c.author_id, c.audio_path, c.duration_ms, null, c.moderation_status
        from public.comments c join public.posts p on p.id = c.post_id where p.community_id = cid
    )
    select i.t, i.id, i.pid, i.author_id, pr.handle::text, i.audio_path, i.duration_ms::int, i.title::text, i.moderation_status::text,
           array_agg(distinct o.reason::text), array_remove(array_agg(o.details::text), null),
           count(distinct o.reporter_id)::int, min(o.created_at)
      from items i
      join open_reports o on o.target_type = i.t and o.target_id = i.id
      left join public.profiles pr on pr.id = i.author_id
     group by i.t, i.id, i.pid, i.author_id, pr.handle, i.audio_path, i.duration_ms, i.title, i.moderation_status
     order by count(distinct o.reporter_id) desc, min(o.created_at);
end $$;

-- A moderator's decision: 'remove' takes the content down, 'keep' restores it; both close its reports.
create or replace function public.resolve_reports(target_kind text, target uuid, decision text)
returns void language plpgsql security definer set search_path = '' as $$
begin
  if decision not in ('remove', 'keep') then
    raise exception 'invalid decision' using errcode = '22023';
  end if;
  -- moderate_content checks that the caller moderates the item's community.
  perform public.moderate_content(target_kind, target, case when decision = 'remove' then 'removed' else 'ok' end);
  update public.reports
     set status = case when decision = 'remove' then 'actioned' else 'dismissed' end
   where target_type = target_kind and target_id = target and status in ('open', 'reviewing');
end $$;

revoke execute on function public.community_reports(uuid) from public, anon;
revoke execute on function public.resolve_reports(text, uuid, text) from public, anon;
grant execute on function public.community_reports(uuid) to authenticated;
grant execute on function public.resolve_reports(text, uuid, text) to authenticated;
revoke execute on function public.auto_hide_reported() from public, anon, authenticated;

commit;

-- ===== supabase/migrations/20261208000012_envelope_size.sql
-- A 2-minute post's visual envelope (30 frames a second, 4 curves) is about 175 KB as jsonb,
-- which the old 120 KB limit rejected: posts longer than ~80 seconds couldn't be published.
begin;

alter table public.posts drop constraint if exists posts_envelope_check;
alter table public.posts add constraint posts_envelope_check check (
  envelope is null or (jsonb_typeof(envelope) = 'object' and pg_column_size(envelope) < 400000));

commit;

-- ===== supabase/migrations/20261208000013_for_you_never_runs_dry.sql
-- For You used to leave out every post you had heard, so on a small app it ran dry fast
-- (Drive mode then had nothing to play). Now heard posts come after everything new instead,
-- and only "Not interested" removes a post for good. The app's exclude list still stops
-- repeats within one session.
begin;

create or replace function public.for_you(lim int default 20, exclude uuid[] default '{}')
returns setof public.post_feed language sql stable security invoker set search_path = '' as $$
  with prefs as (
    select coalesce((select personalised from public.user_feed_prefs where user_id = auth.uid()), true) as personalised,
           coalesce((select muted_community_ids from public.user_feed_prefs where user_id = auth.uid()), '{}') as muted
  ),
  hist as (
    select p.community_id, p.author_id, p.sound_features,
           case i.event
             when 'finish' then 1.0
             when 'replay' then 1.2
             when 'react' then 1.5
             when 'comment' then 1.5
             when 'skip' then -0.6
             when 'show_less' then -1.0
             when 'not_interested' then -1.5
             else coalesce(least(i.listen_ms::float / nullif(p.duration_ms, 0), 1.0) - 0.4, 0)
           end as w
      from public.interactions i
      join public.posts p on p.id = i.post_id
     where i.user_id = auth.uid() and i.created_at > now() - interval '60 days'
     order by i.created_at desc
     limit 1000
  ),
  taste as (
    select public.avg(sound_features) filter (where w > 0) as liked,
           public.avg(sound_features) filter (where w < 0) as disliked
      from hist where sound_features is not null
  ),
  comm as (select community_id, sum(w) as s from hist group by community_id),
  ppl as (select author_id, sum(w) as s from hist group by author_id)
  select f.*
    from public.post_feed f
    join public.posts p on p.id = f.id
    left join public.post_stats st on st.post_id = f.id
    left join comm on comm.community_id = f.community_id
    left join ppl on ppl.author_id = f.author_id
    cross join taste
    cross join prefs
   where f.moderation_status = 'ok'
     and f.author_id <> auth.uid()
     and f.created_at > now() - interval '30 days'
     and f.id <> all (exclude)
     and not (f.community_id = any (prefs.muted))
     -- Only "not interested" removes a post for good; heard posts just sink (below).
     and not exists (select 1 from public.interactions i
                      where i.user_id = auth.uid() and i.post_id = f.id and i.event in ('not_interested', 'show_less'))
   order by (
       case when prefs.personalised then
           coalesce(nullif(1 - (p.sound_features operator(public.<=>) taste.liked), 'NaN'), 0) * 1.0
         - coalesce(nullif(1 - (p.sound_features operator(public.<=>) taste.disliked), 'NaN'), 0) * 0.4
         + tanh(coalesce(comm.s, 0) / 4) * 1.0
         + tanh(coalesce(ppl.s, 0) / 3) * 0.8
         + case when exists (select 1 from public.follows w
                              where w.follower_id = auth.uid() and w.followee_id = f.author_id) then 0.6 else 0 end
         + case when exists (select 1 from public.community_members m
                              where m.user_id = auth.uid() and m.community_id = f.community_id and not m.banned) then 0.5 else 0 end
       else 0 end
     + exp(-extract(epoch from now() - f.created_at) / 172800.0) * 0.8           -- fresh: halves in ~1.4 days
     + ((coalesce(st.finishes, 0) + 1.0) / (coalesce(st.views, 0) + 2.0) - 0.5) * 0.8  -- others finish it
     + random() * 0.35                                                          -- discovery
     - case when exists (select 1 from public.interactions i where i.user_id = auth.uid() and i.post_id = f.id)
            then 10 else 0 end                                                  -- heard: after everything new
   ) desc
   limit least(greatest(lim, 1), 50)
$$;

commit;

-- ===== supabase/migrations/20261208000014_count_listens_after_reactions.sql
-- A listen counts as a view even if you reacted or commented first.
--
-- The "a repeat play within an hour isn't counted again" rule looked at every earlier
-- interaction, including the 'react' and 'comment' the app logs. Reacting while a post plays
-- happens before its listen is logged, so that listen (and its finish) were never counted, and
-- the posts people liked most looked less popular to For You. Now only earlier plays count.
begin;

create or replace function public.count_interaction()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if new.event not in ('listen', 'finish', 'skip', 'replay') then return null; end if;
  -- Repeat plays within an hour don't inflate a post's numbers (reactions and comments aren't plays).
  if exists (select 1 from public.interactions i
              where i.user_id = new.user_id and i.post_id = new.post_id and i.id <> new.id
                and i.event in ('listen', 'finish', 'skip', 'replay')
                and i.created_at > now() - interval '1 hour') then
    return null;
  end if;
  update public.post_stats
     set views = views + 1,
         finishes = finishes + (new.event = 'finish')::int,
         skips = skips + (new.event = 'skip')::int,
         updated_at = now()
   where post_id = new.post_id;
  return null;
end $$;

commit;

-- ===== supabase/seed.sql
-- Starter communities so onboarding's "pick 3+" has something to show on a fresh database.
-- owner_id is null: these are house communities until staff assign moderators.
insert into public.communities (name, description, category) values
  ('Late Night Thoughts', 'The ideas that only show up after midnight.', 'wellbeing'),
  ('Shower Thoughts', 'Small revelations, spoken out loud.', 'comedy'),
  ('Indie Music', 'Share tracks you love and say why.', 'music'),
  ('Bedroom Producers', 'Beats, mixes and gear talk.', 'music'),
  ('Stand-up Practice', 'Try a bit. Get a laugh (or not).', 'comedy'),
  ('Tech Talk', 'Gadgets, apps and where it is all going.', 'tech'),
  ('Indie Devs', 'Building things on your own.', 'tech'),
  ('Retro Gaming', 'Cartridges, pixels and memories.', 'gaming'),
  ('Premier League', 'Match reactions and hot takes.', 'sports'),
  ('NFL Sundays', 'Every game, every week.', 'sports'),
  ('Book Club', 'What are you reading? Tell us in two minutes.', 'books'),
  ('Film Buffs', 'Reviews, recommendations and rants.', 'film_tv'),
  ('Space & Astronomy', 'Rockets, planets and the night sky.', 'science'),
  ('Mental Health Check-in', 'A kind place to talk. Not a substitute for professional help.', 'wellbeing'),
  ('Language Exchange', 'Practise speaking with people around the world.', 'learning'),
  ('Side Hustles', 'Small businesses and the people running them.', 'business'),
  ('Home Cooking', 'Recipes told, not typed.', 'food'),
  ('Travel Stories', 'Where you went and what happened.', 'travel'),
  ('London', 'Life in the capital.', 'local'),
  ('New York', 'The city that never stops talking.', 'local')
on conflict (name) do nothing;

