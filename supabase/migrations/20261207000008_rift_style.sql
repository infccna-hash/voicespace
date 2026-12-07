-- The Rift redesign: a new "rift" visual style (the brand portal), now the default.

alter table public.posts drop constraint posts_visual_style_check;
alter table public.posts add constraint posts_visual_style_check check (visual_style in (
  'rift','bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal'));

alter table public.comments drop constraint comments_visual_style_check;
alter table public.comments add constraint comments_visual_style_check check (visual_style in (
  'rift','bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal'));
