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
