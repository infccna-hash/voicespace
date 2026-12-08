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
