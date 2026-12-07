-- Starter communities so onboarding's "pick 3+" has something to show on a fresh database.
-- owner_id is null: these are house communities until staff assign moderators.
insert into public.communities (name, description, category) values
  ('Late Night Thoughts', 'The ideas that only show up after midnight.', 'wellbeing'),
  ('Shower Thoughts', 'Small revelations, spoken out loud.', 'comedy'),
  ('Indie Music', 'Share tracks you love and say why.', 'music'),
  ('Bedroom Producers', 'Beats, mixes and gear talk.', 'music'),
  ('Stand-up Practice', 'Try a bit. Get a laugh (or not).', 'comedy'),
  ('Tech Talk', 'Gadgets, apps and where it is all going.', 'tech'),
  ('Indie Devs', 'Building things on your own.', 'tech'),
  ('Retro Gaming', 'Cartridges, pixels and memories.', 'gaming'),
  ('Premier League', 'Match reactions and hot takes.', 'sports'),
  ('NFL Sundays', 'Every game, every week.', 'sports'),
  ('Book Club', 'What are you reading? Tell us in two minutes.', 'books'),
  ('Film Buffs', 'Reviews, recommendations and rants.', 'film_tv'),
  ('Space & Astronomy', 'Rockets, planets and the night sky.', 'science'),
  ('Mental Health Check-in', 'A kind place to talk. Not a substitute for professional help.', 'wellbeing'),
  ('Language Exchange', 'Practise speaking with people around the world.', 'learning'),
  ('Side Hustles', 'Small businesses and the people running them.', 'business'),
  ('Home Cooking', 'Recipes told, not typed.', 'food'),
  ('Travel Stories', 'Where you went and what happened.', 'travel'),
  ('London', 'Life in the capital.', 'local'),
  ('New York', 'The city that never stops talking.', 'local')
on conflict (name) do nothing;
