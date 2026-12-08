-- Behavioural RLS tests. Run as supabase_admin after the migrations; everything is rolled back.
--   psql -v ON_ERROR_STOP=1 -f supabase/tests/01_rls_test.sql
\set QUIET on
begin;

create function pg_temp.as_user(uid uuid) returns void language plpgsql as $$
begin
  perform set_config('request.jwt.claims', json_build_object('sub', uid, 'role', 'authenticated')::text, true);
  perform set_config('request.jwt.claim.sub', uid::text, true);  -- older auth.uid() reads this
  execute 'set local role authenticated';
end $$;

create function pg_temp.as_admin() returns void language plpgsql as $$
begin execute 'reset role'; end $$;

-- Assert a statement fails.
create function pg_temp.must_fail(stmt text, label text) returns void language plpgsql as $$
begin
  begin
    execute stmt;
  exception when others then
    raise notice 'PASS  % (%)', label, sqlerrm;
    return;
  end;
  raise exception 'FAIL  % : statement succeeded', label;
end $$;

create function pg_temp.check(ok boolean, label text) returns void language plpgsql as $$
begin
  if ok then raise notice 'PASS  %', label; else raise exception 'FAIL  %', label; end if;
end $$;

insert into auth.users (id, email) values
  ('00000000-0000-0000-0000-00000000000a', 'a@test'),
  ('00000000-0000-0000-0000-00000000000b', 'b@test'),
  ('00000000-0000-0000-0000-00000000000c', 'c@test'),
  ('00000000-0000-0000-0000-00000000000d', 'd@test');

select pg_temp.check((select count(*) = 4 from public.profiles
                      where id::text like '00000000-0000-0000-0000-00000000000%'), 'profile row auto-created');

-- ── age gate
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select pg_temp.must_fail($$select public.confirm_age((current_date - interval '10 years')::date)$$, 'under-13 rejected');
select pg_temp.check(not (select birth_year_verified from public.profiles where id = auth.uid()), 'flag unchanged after rejection');
select public.confirm_age('1995-04-01');
select pg_temp.check((select birth_year_verified from public.profiles where id = auth.uid()), 'adult verified');
select pg_temp.must_fail($$update public.profiles set birth_year_verified = true where id = '00000000-0000-0000-0000-00000000000b'$$,
                         'cannot set age flag directly');

-- ── handles
select pg_temp.must_fail($$update public.profiles set handle = 'Bad Handle!' where id = auth.uid()$$, 'invalid handle rejected');
update public.profiles set handle = 'alice' where id = auth.uid();
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.must_fail($$update public.profiles set handle = 'ALICE' where id = auth.uid()$$, 'case-insensitive unique handle');
update public.profiles set handle = 'bob' where id = auth.uid();
update public.profiles set handle = 'mallory' where id = '00000000-0000-0000-0000-00000000000a';
select pg_temp.check((select handle::text from public.profiles where id = '00000000-0000-0000-0000-00000000000a') = 'alice',
                     'cannot edit someone else''s profile');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
update public.profiles set handle = 'carol' where id = auth.uid();

-- ── communities
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
insert into public.communities (id, name, category, owner_id)
values ('10000000-0000-0000-0000-000000000001', 'Test Club', 'tech', auth.uid());
select pg_temp.check((select role from public.community_members
                      where community_id = '10000000-0000-0000-0000-000000000001' and user_id = auth.uid()) = 'owner',
                     'creator becomes owner');
select pg_temp.must_fail($$insert into public.communities (name, category, owner_id)
                           values ('Spoof', 'tech', '00000000-0000-0000-0000-00000000000b')$$, 'cannot create community owned by someone else');
delete from public.community_members
 where community_id = '10000000-0000-0000-0000-000000000001' and user_id = auth.uid();
select pg_temp.check(exists (select 1 from public.community_members
                             where community_id = '10000000-0000-0000-0000-000000000001' and role = 'owner'),
                     'owner cannot leave');

select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.must_fail($$insert into public.community_members (community_id, user_id, role)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), 'moderator')$$, 'cannot self-promote on join');
insert into public.community_members (community_id, user_id) values ('10000000-0000-0000-0000-000000000001', auth.uid());
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
insert into public.community_members (community_id, user_id) values ('10000000-0000-0000-0000-000000000001', auth.uid());
select pg_temp.check((select member_count from public.communities where id = '10000000-0000-0000-0000-000000000001') = 3,
                     'member_count tracks joins');
select pg_temp.must_fail($$select public.set_member_banned('10000000-0000-0000-0000-000000000001',
                           '00000000-0000-0000-0000-00000000000b', true)$$, 'plain member cannot ban');
select pg_temp.must_fail($$update public.community_members set role = 'owner' where user_id = auth.uid()$$, 'cannot edit own role');

-- owner bans B
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select public.set_member_banned('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000b', true);
select pg_temp.check((select member_count from public.communities where id = '10000000-0000-0000-0000-000000000001') = 2,
                     'ban drops member_count');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
delete from public.community_members where community_id = '10000000-0000-0000-0000-000000000001' and user_id = auth.uid();
select pg_temp.as_admin();
select pg_temp.check((select banned from public.community_members
                      where community_id = '10000000-0000-0000-0000-000000000001' and user_id = '00000000-0000-0000-0000-00000000000b'),
                     'banned user cannot delete ban by leaving');

-- ── posts
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/x.m4a', 5000)$$,
                         'banned user cannot post');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms, moderation_status)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/x.m4a', 5000, 'ok')$$,
                         'cannot self-approve post');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), '00000000-0000-0000-0000-00000000000c/x.m4a', 5000)$$,
                         'cannot reference audio in another user''s folder');
-- The moderation rules below are tested with the temporary auto-approval (phase 2–6) paused.
select pg_temp.as_admin();
do $$ begin
  if exists (select 1 from pg_trigger where tgname = 'posts_auto_approve') then
    alter table public.posts disable trigger posts_auto_approve;
  end if;
end $$;
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
insert into public.posts (id, community_id, author_id, audio_path, duration_ms)
values ('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', auth.uid(),
        '00000000-0000-0000-0000-00000000000a/p1.m4a', 5000);
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.check(not exists (select 1 from public.posts where id = '20000000-0000-0000-0000-000000000001'),
                     'pending post hidden from others');
select pg_temp.as_admin();
update public.posts set moderation_status = 'ok' where id = '20000000-0000-0000-0000-000000000001';
insert into storage.objects (bucket_id, name) values ('post-audio', '00000000-0000-0000-0000-00000000000a/p1.m4a');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.check(exists (select 1 from public.posts where id = '20000000-0000-0000-0000-000000000001'),
                     'approved post visible');
select pg_temp.check(exists (select 1 from storage.objects where name = '00000000-0000-0000-0000-00000000000a/p1.m4a'),
                     'audio of visible post readable');
insert into public.reactions (post_id, user_id, type) values ('20000000-0000-0000-0000-000000000001', auth.uid(), 'fire');
select pg_temp.check((select reactions from public.post_stats where post_id = '20000000-0000-0000-0000-000000000001') = 1,
                     'reaction counted');
select pg_temp.must_fail($$insert into public.reactions (post_id, user_id, type)
                           values ('20000000-0000-0000-0000-000000000001', auth.uid(), 'laugh')$$, 'one reaction per user');
insert into public.blocks (blocker_id, blocked_id) values (auth.uid(), '00000000-0000-0000-0000-00000000000a');
select pg_temp.check(not exists (select 1 from public.posts where id = '20000000-0000-0000-0000-000000000001'),
                     'blocked author''s posts hidden');
select pg_temp.check(not exists (select 1 from storage.objects where name = '00000000-0000-0000-0000-00000000000a/p1.m4a'),
                     'blocked author''s audio unreadable');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.check(not exists (select 1 from public.posts where id = '20000000-0000-0000-0000-000000000001'),
                     'banned member cannot see community posts');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
delete from public.blocks where blocker_id = auth.uid();
select pg_temp.as_admin();
do $$ begin
  if exists (select 1 from pg_trigger where tgname = 'posts_auto_approve') then
    alter table public.posts enable trigger posts_auto_approve;
  end if;
end $$;

-- ── feeds (and the temporary auto-approval)
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
insert into public.posts (id, community_id, author_id, audio_path, duration_ms, title)
values ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', auth.uid(),
        '00000000-0000-0000-0000-00000000000c/p2.m4a', 8000, 'Carol speaks');
select pg_temp.check((select moderation_status from public.posts where id = '20000000-0000-0000-0000-000000000002') = 'ok',
                     'new post auto-approved (temporary, until phase 7)');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select pg_temp.check((select array_agg(id::text order by created_at desc, id)
                        from public.community_posts('10000000-0000-0000-0000-000000000001'))
                     = array['20000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002'],
                     'community feed lists visible posts, newest first');
select pg_temp.check((select count(*) from public.community_posts('10000000-0000-0000-0000-000000000001', 'top')) = 2,
                     'community top feed works');
select pg_temp.check((select count(*) from public.community_posts('10000000-0000-0000-0000-000000000001', 'new', 1, 1)) = 1,
                     'feed paging');
select pg_temp.check((select count(*) from public.my_communities_posts()) = 2, 'joined-communities feed');
select pg_temp.check((select count(*) from public.following_posts()) = 0, 'following feed empty before following');
insert into public.follows (follower_id, followee_id) values (auth.uid(), '00000000-0000-0000-0000-00000000000c');
select pg_temp.check((select array_agg(id::text) from public.following_posts())
                     = array['20000000-0000-0000-0000-000000000002'], 'following feed shows followed author');
insert into public.blocks (blocker_id, blocked_id) values (auth.uid(), '00000000-0000-0000-0000-00000000000c');
select pg_temp.check((select count(*) from public.following_posts()) = 0, 'feeds respect blocks');
select pg_temp.check((select author_handle from public.post_feed where id = '20000000-0000-0000-0000-000000000001') = 'alice',
                     'post_feed carries author handle');
delete from public.blocks where blocker_id = auth.uid();
delete from public.follows where follower_id = auth.uid() and followee_id = '00000000-0000-0000-0000-00000000000c';
-- C is a plain member (moderators see everything in their community, blocked or not).
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
insert into public.blocks (blocker_id, blocked_id) values (auth.uid(), '00000000-0000-0000-0000-00000000000a');
select pg_temp.check(not exists (select 1 from public.post_feed where author_id = '00000000-0000-0000-0000-00000000000a'),
                     'post_feed view respects blocks');
delete from public.blocks where blocker_id = auth.uid();
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.check((select count(*) from public.community_posts('10000000-0000-0000-0000-000000000001')) = 0,
                     'banned member gets empty community feed');

-- ── chat
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select pg_temp.must_fail($$insert into public.conversations (is_group) values (false)$$, 'conversations only via RPC');
select set_config('test.cid', public.start_conversation(array['00000000-0000-0000-0000-00000000000c']::uuid[])::text, true);
select pg_temp.check(public.start_conversation(array['00000000-0000-0000-0000-00000000000c']::uuid[])::text
                     = current_setting('test.cid'), '1:1 conversation reused');
select pg_temp.check(not (select accepted from public.conversation_members
                          where conversation_id = current_setting('test.cid')::uuid
                            and user_id = '00000000-0000-0000-0000-00000000000c'), 'non-follower gets a request');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.must_fail($$insert into public.messages (conversation_id, sender_id, audio_path, duration_ms)
                           values (current_setting('test.cid')::uuid, auth.uid(), auth.uid() || '/m.m4a', 3000)$$,
                         'cannot reply before accepting');
update public.conversation_members set accepted = true
 where conversation_id = current_setting('test.cid')::uuid and user_id = auth.uid();
insert into public.messages (conversation_id, sender_id, audio_path, duration_ms)
values (current_setting('test.cid')::uuid, auth.uid(), auth.uid() || '/m.m4a', 3000);
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
select pg_temp.check(not exists (select 1 from public.messages), 'outsider sees no messages');
select pg_temp.check(not exists (select 1 from public.conversation_members), 'outsider sees no members');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.check((select count(*) from public.conversation_members
                      where conversation_id = current_setting('test.cid')::uuid) = 2, 'member sees co-members (no recursion)');

-- B follows A, so B is auto-accepted
select pg_temp.as_user('00000000-0000-0000-0000-00000000000b');
insert into public.follows (follower_id, followee_id) values (auth.uid(), '00000000-0000-0000-0000-00000000000a');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select set_config('test.cid2', public.start_conversation(array['00000000-0000-0000-0000-00000000000b']::uuid[])::text, true);
select pg_temp.check((select accepted from public.conversation_members
                      where conversation_id = current_setting('test.cid2')::uuid
                        and user_id = '00000000-0000-0000-0000-00000000000b'), 'follower auto-accepted');

-- ── account deletion hands community to the next member
select pg_temp.as_admin();
delete from auth.users where id = '00000000-0000-0000-0000-00000000000a';
select pg_temp.check((select owner_id from public.communities where id = '10000000-0000-0000-0000-000000000001')
                     = '00000000-0000-0000-0000-00000000000c', 'ownership passes on owner deletion');
select pg_temp.check(not exists (select 1 from public.posts where author_id = '00000000-0000-0000-0000-00000000000a'),
                     'deleted user''s posts removed');

-- ── a community nobody can inherit is removed with its owner; starter communities stay
select pg_temp.as_user('00000000-0000-0000-0000-00000000000d');
insert into public.communities (id, name, category, owner_id)
values ('10000000-0000-0000-0000-000000000009', 'Solo Club', 'tech', auth.uid());
select pg_temp.as_admin();
select set_config('test.starters', (select count(*) from public.communities where owner_id is null)::text, true);
delete from auth.users where id = '00000000-0000-0000-0000-00000000000d';
select pg_temp.check(not exists (select 1 from public.communities where id = '10000000-0000-0000-0000-000000000009'),
                     'abandoned community removed with its owner');
select pg_temp.check((select count(*) from public.communities where owner_id is null)::text = current_setting('test.starters'),
                     'ownerless starter communities untouched');

-- ── effects and visuals (migration 07)
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
insert into public.posts (id, community_id, author_id, audio_path, duration_ms, effect, visual_style, visual_palette, envelope)
values ('20000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000001', auth.uid(),
        '00000000-0000-0000-0000-00000000000c/p3.m4a', 3000, 'anonymous', 'aurora', 'ocean',
        '{"v":1,"fps":30,"rms":[1,2],"low":[1,2],"mid":[1,2],"high":[1,2]}');
select pg_temp.check((select visual_style || '/' || visual_palette || '/' || effect from public.post_feed
                      where id = '20000000-0000-0000-0000-000000000003') = 'aurora/ocean/anonymous',
                     'post_feed exposes style, palette and effect');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms, effect)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/x.m4a', 3000, 'chipmunk')$$,
                         'unknown effect rejected');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms, visual_palette)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/x.m4a', 3000, 'plaid')$$,
                         'unknown palette rejected');
select pg_temp.must_fail($$insert into public.posts (community_id, author_id, audio_path, duration_ms, envelope)
                           values ('10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/x.m4a', 3000, '[1,2,3]')$$,
                         'envelope must be an object');
-- migration 12: a full 2-minute envelope (3600 frames x 4 curves) fits
insert into public.posts (community_id, author_id, audio_path, duration_ms, envelope)
select '10000000-0000-0000-0000-000000000001', auth.uid(), auth.uid() || '/long.m4a', 120000,
       jsonb_build_object('v', 1, 'fps', 30, 'rms', a, 'low', a, 'mid', a, 'high', a)
from (select jsonb_agg((random() * 100)::int) a from generate_series(1, 3600)) g;
select pg_temp.check(exists(select 1 from public.posts where audio_path like '%/long.m4a'), '2-minute envelope accepted');

-- ── rift style (migration 08)
reset role;
update public.posts set visual_style = 'rift' where id = '20000000-0000-0000-0000-000000000003';
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.check((select visual_style from public.post_feed where id = '20000000-0000-0000-0000-000000000003') = 'rift',
                     'rift visual style accepted');

-- ── For You (migration 09). User e is new here (d was deleted by an earlier test).
select pg_temp.as_admin();
insert into auth.users (id, email) values ('00000000-0000-0000-0000-00000000000e', 'e@test');
insert into public.community_members (community_id, user_id) values ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000e');
insert into public.posts (id, community_id, author_id, audio_path, duration_ms, moderation_status, sound_features) values
  ('30000000-0000-0000-0000-0000000000a1', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000c', 'c/a1.m4a', 20000, 'ok', '[1,1,1,1,1,1,1,1,1,1,1,1]'),
  ('30000000-0000-0000-0000-0000000000a2', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000c', 'c/a2.m4a', 20000, 'ok', '[1,0.9,1,1,0.8,1,1,1,1,0.9,1,1]'),
  ('30000000-0000-0000-0000-0000000000b1', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000c', 'c/b1.m4a', 20000, 'ok', '[-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1,-1]'),
  ('30000000-0000-0000-0000-0000000000b2', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000c', 'c/b2.m4a', 20000, 'ok', '[-1,-0.9,-1,-1,-0.8,-1,-1,-1,-1,-0.9,-1,-1]'),
  ('30000000-0000-0000-0000-0000000000d1', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-00000000000e', 'e/d1.m4a', 20000, 'ok', '[1,1,1,1,1,1,1,1,1,1,1,1]');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
insert into public.interactions (user_id, post_id, event, listen_ms) values
  (auth.uid(), '30000000-0000-0000-0000-0000000000a1', 'finish', 20000),
  (auth.uid(), '30000000-0000-0000-0000-0000000000b1', 'skip', 1500);
select pg_temp.check(
  (select max(ordinality) filter (where id in ('30000000-0000-0000-0000-0000000000a2', '30000000-0000-0000-0000-0000000000b2'))
        < min(ordinality) filter (where id in ('30000000-0000-0000-0000-0000000000a1', '30000000-0000-0000-0000-0000000000b1'))
     from public.for_you(50) with ordinality),
  'for_you puts what you already heard after everything new (migration 13)');
insert into public.interactions (user_id, post_id, event) values (auth.uid(), '30000000-0000-0000-0000-0000000000b2', 'not_interested');
select pg_temp.check(not exists (select 1 from public.for_you(50) f where f.id = '30000000-0000-0000-0000-0000000000b2'),
                     'for_you leaves out what you marked not interested');
delete from public.interactions where user_id = auth.uid() and event = 'not_interested';
select pg_temp.check(not exists (select 1 from public.for_you(50) f where f.author_id = auth.uid()), 'for_you leaves out your own posts');
select pg_temp.check(
  (select array_position(array_agg(id), '30000000-0000-0000-0000-0000000000a2') < array_position(array_agg(id), '30000000-0000-0000-0000-0000000000b2')
     from public.for_you(50)),
  'for_you ranks a post that sounds like what you finished above one like what you skipped');
select pg_temp.check(not exists (select 1 from public.for_you(50, array['30000000-0000-0000-0000-0000000000a2']::uuid[]) f
                                  where f.id = '30000000-0000-0000-0000-0000000000a2'), 'for_you honours exclude');
select pg_temp.as_admin();
select pg_temp.check((select views = 1 and finishes = 1 from public.post_stats where post_id = '30000000-0000-0000-0000-0000000000a1'),
                     'a finish is counted in post_stats');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
insert into public.interactions (user_id, post_id, event) values (auth.uid(), '30000000-0000-0000-0000-0000000000a1', 'finish');
select pg_temp.as_admin();
select pg_temp.check((select views = 1 from public.post_stats where post_id = '30000000-0000-0000-0000-0000000000a1'),
                     'a repeat within the hour is not counted again');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
select pg_temp.must_fail($$insert into public.interactions (user_id, post_id, event)
                           values ('00000000-0000-0000-0000-00000000000c', '30000000-0000-0000-0000-0000000000a2', 'finish')$$,
                         'cannot log listening for someone else');
select public.reset_recommendations();
select pg_temp.check(not exists (select 1 from public.interactions where user_id = auth.uid()), 'reset clears your listening history');
select pg_temp.check(exists (select 1 from public.for_you(50) f where f.id = '30000000-0000-0000-0000-0000000000a1'),
                     'after a reset, heard posts come back');

-- ── a listen after reacting still counts (migration 14); the app logs the reaction itself
insert into public.reactions (post_id, user_id, type) values ('30000000-0000-0000-0000-0000000000a2', auth.uid(), 'fire');
insert into public.interactions (user_id, post_id, event) values (auth.uid(), '30000000-0000-0000-0000-0000000000a2', 'react');
select pg_temp.as_admin();
select views as a2_views_before from public.post_stats where post_id = '30000000-0000-0000-0000-0000000000a2' \gset
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
insert into public.interactions (user_id, post_id, event, listen_ms) values (auth.uid(), '30000000-0000-0000-0000-0000000000a2', 'finish', 20000);
select pg_temp.as_admin();
select pg_temp.check((select views from public.post_stats where post_id = '30000000-0000-0000-0000-0000000000a2') = :a2_views_before + 1,
                     'a listen right after reacting still counts as a view');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');

-- ── chat list (migration 10)
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
select public.start_conversation(array['00000000-0000-0000-0000-00000000000c']::uuid[]) as conv \gset
insert into public.messages (conversation_id, sender_id, audio_path, duration_ms)
  values (:'conv', auth.uid(), auth.uid()::text || '/m1.m4a', 1500);
select pg_temp.check((select last_duration = 1500 and unread = 0 and jsonb_array_length(members) = 1
                        from public.my_conversations() where id = :'conv'), 'my_conversations shows the latest message');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000c');
select pg_temp.check((select unread = 1 from public.my_conversations() where id = :'conv'), 'the recipient sees 1 unread');
update public.conversation_members set last_read_at = now(), accepted = true where conversation_id = :'conv' and user_id = auth.uid();
select pg_temp.check((select unread = 0 and accepted from public.my_conversations() where id = :'conv'), 'reading clears unread');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000a');
select pg_temp.check(not exists (select 1 from public.my_conversations() where id = :'conv'), 'outsiders do not see the conversation');

-- ── moderation (migration 11)
select pg_temp.as_admin();
insert into auth.users (id, email) values ('00000000-0000-0000-0000-00000000000f', 'f@test'), ('00000000-0000-0000-0000-000000000010', 'g@test');
select user_id as owner from public.community_members
 where community_id = '10000000-0000-0000-0000-000000000001' and role = 'owner' limit 1 \gset
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
insert into public.reports (reporter_id, target_type, target_id, reason) values (auth.uid(), 'post', '30000000-0000-0000-0000-0000000000b2', 'spam');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000f');
insert into public.reports (reporter_id, target_type, target_id, reason) values (auth.uid(), 'post', '30000000-0000-0000-0000-0000000000b2', 'hate');
select pg_temp.as_admin();
select pg_temp.check((select moderation_status = 'ok' from public.posts where id = '30000000-0000-0000-0000-0000000000b2'), 'two reports do not hide a post');
select pg_temp.as_user('00000000-0000-0000-0000-000000000010');
insert into public.reports (reporter_id, target_type, target_id, reason, details) values (auth.uid(), 'post', '30000000-0000-0000-0000-0000000000b2', 'spam', 'ads');
select pg_temp.as_admin();
select pg_temp.check((select moderation_status = 'hidden' from public.posts where id = '30000000-0000-0000-0000-0000000000b2'), 'three reporters hide a post for review');
select pg_temp.as_user('00000000-0000-0000-0000-00000000000e');
select pg_temp.must_fail($$select * from public.community_reports('10000000-0000-0000-0000-000000000001')$$, 'members cannot see the report queue');
select pg_temp.must_fail($$select public.resolve_reports('post', '30000000-0000-0000-0000-0000000000b2', 'keep')$$, 'members cannot resolve reports');
select pg_temp.as_user(:'owner');
select pg_temp.check((select reports = 3 and 'hate' = any(reasons) and 'ads' = any(details)
                        from public.community_reports('10000000-0000-0000-0000-000000000001')
                       where target_id = '30000000-0000-0000-0000-0000000000b2'), 'moderators see grouped reports');
select public.resolve_reports('post', '30000000-0000-0000-0000-0000000000b2', 'keep');
select pg_temp.check(not exists (select 1 from public.community_reports('10000000-0000-0000-0000-000000000001')
                                  where target_id = '30000000-0000-0000-0000-0000000000b2'), 'resolved reports leave the queue');
select pg_temp.as_admin();
select pg_temp.check((select moderation_status = 'ok' from public.posts where id = '30000000-0000-0000-0000-0000000000b2'), 'keep restores the post');
select pg_temp.check((select bool_and(status = 'dismissed') from public.reports where target_id = '30000000-0000-0000-0000-0000000000b2'), 'keep dismisses the reports');

\echo ALL RLS TESTS PASSED
rollback;
