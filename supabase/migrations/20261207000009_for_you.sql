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
