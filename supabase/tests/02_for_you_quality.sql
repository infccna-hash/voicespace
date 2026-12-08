-- For You quality check: does the algorithm learn what a listener likes?
-- Run as supabase_admin after the migrations; everything is rolled back.
--   psql -v ON_ERROR_STOP=1 -f supabase/tests/02_for_you_quality.sql
--
-- Two simulated listeners with known tastes listen to For You for 6 rounds of 10 posts:
-- they finish posts that sound like their taste and skip the rest. We measure how many of each
-- round's posts match their taste. A learning algorithm starts near 50% and climbs.
-- Every change to for_you() must keep these scores at or above the bars below.
\set QUIET on
\pset tuples_only on
begin;
select setseed(0.42);

create function pg_temp.as_user(uid uuid) returns void language plpgsql as $$
begin
  perform set_config('request.jwt.claims', json_build_object('sub', uid, 'role', 'authenticated')::text, true);
  perform set_config('request.jwt.claim.sub', uid::text, true);
  execute 'set local role authenticated';
end $$;
create function pg_temp.check(ok boolean, label text) returns void language plpgsql as $$
begin
  if ok then raise notice 'PASS  %', label; else raise exception 'FAIL  %', label; end if;
end $$;

-- One author, two listeners, one community they all belong to.
insert into auth.users (id, email) values
  ('00000000-0000-0000-0000-0000000000a0', 'author@q'),
  ('00000000-0000-0000-0000-0000000000a1', 'calm@q'),
  ('00000000-0000-0000-0000-0000000000a2', 'hype@q');
insert into public.communities (id, name, category, owner_id)
  values ('40000000-0000-0000-0000-000000000001', 'Quality Lab', 'other', '00000000-0000-0000-0000-0000000000a0');
insert into public.community_members (community_id, user_id) values
  ('40000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000a1'),
  ('40000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000a2')
  on conflict do nothing;

-- 120 posts: half "calm" (low energy, deep, slow, roomy), half "hype" (the opposite),
-- each with some natural variation. The kind is kept in the title for scoring.
insert into public.posts (community_id, author_id, audio_path, duration_ms, moderation_status, title, sound_features)
select '40000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-0000000000a0',
       '00000000-0000-0000-0000-0000000000a0/q' || g || '.m4a', 20000, 'ok',
       case when g % 2 = 0 then 'calm' else 'hype' end,
       (select ('[' || string_agg(round(((case when g % 2 = 0 then -0.6 else 0.6 end) * (case when k % 3 = 0 then -1 else 1 end)
                                        + (random() - 0.5) * 0.9)::numeric, 3)::text, ',') || ']')
          from generate_series(1, 12) k)::vector
  from generate_series(1, 120) g;

-- Simulate: each round, take For You's top 10 (excluding what this session already got),
-- finish matches (full listen), skip the rest (1.5 s). Returns the match rate per round.
create function pg_temp.simulate(listener uuid, likes text, rounds int) returns float[] language plpgsql as $$
declare
  shown uuid[] := '{}';
  rates float[] := '{}';
  hits int; n int; r record;
begin
  perform pg_temp.as_user(listener);
  for round in 1..rounds loop
    hits := 0; n := 0;
    for r in select f.id, f.title from public.for_you(10, shown) f loop
      n := n + 1;
      shown := shown || r.id;
      if r.title = likes then
        hits := hits + 1;
        insert into public.interactions (user_id, post_id, event, listen_ms) values (listener, r.id, 'finish', 20000);
      else
        insert into public.interactions (user_id, post_id, event, listen_ms) values (listener, r.id, 'skip', 1500);
      end if;
    end loop;
    rates := rates || (case when n = 0 then 0 else hits::float / n end);
  end loop;
  execute 'reset role';
  return rates;
end $$;

select pg_temp.simulate('00000000-0000-0000-0000-0000000000a1', 'calm', 6) as calm \gset
select pg_temp.simulate('00000000-0000-0000-0000-0000000000a2', 'hype', 6) as hype \gset
\echo calm listener, match rate per round: :calm
\echo hype listener, match rate per round: :hype

-- The bars. Round 1 has no history, so anything goes; later rounds must have learned.
select pg_temp.check((select avg(x) from unnest((:'calm')::float[]) with ordinality t(x, i) where i >= 4) >= 0.8,
                     'calm listener: at least 80% of rounds 4-6 match their taste');
select pg_temp.check((select avg(x) from unnest((:'hype')::float[]) with ordinality t(x, i) where i >= 4) >= 0.8,
                     'hype listener: at least 80% of rounds 4-6 match their taste');
select pg_temp.check(((:'calm')::float[])[6] >= ((:'calm')::float[])[1] and ((:'hype')::float[])[6] >= ((:'hype')::float[])[1],
                     'both listeners get better matches at the end than at the start');

\echo ALL FOR YOU QUALITY TESTS PASSED
rollback;
