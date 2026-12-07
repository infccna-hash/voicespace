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
