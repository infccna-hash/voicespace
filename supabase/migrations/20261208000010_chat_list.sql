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
