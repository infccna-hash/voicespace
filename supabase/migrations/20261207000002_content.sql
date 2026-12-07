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
