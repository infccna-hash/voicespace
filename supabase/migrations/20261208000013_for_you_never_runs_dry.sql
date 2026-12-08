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
