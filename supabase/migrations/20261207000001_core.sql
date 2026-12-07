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
