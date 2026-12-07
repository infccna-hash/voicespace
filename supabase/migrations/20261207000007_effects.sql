-- Phase 3: voice effects and playback visuals.

-- Only known effect and palette keys can be stored (they match the app's enums).
alter table public.posts
  add constraint posts_effect_check check (effect is null or effect in (
    'none','deep','high','robot','echo','radio','telephone','anonymous')),
  add constraint posts_visual_palette_check check (visual_palette in (
    'default','sunset','ocean','forest','neon','mono','candy','ember'));

alter table public.comments
  add constraint comments_effect_check check (effect is null or effect in (
    'none','deep','high','robot','echo','radio','telephone','anonymous')),
  add constraint comments_visual_style_check check (visual_style in (
    'bars','circle_pulse','orb','particles','aurora','neon_wave','oscilloscope','minimal')),
  add constraint comments_visual_palette_check check (visual_palette in (
    'default','sunset','ocean','forest','neon','mono','candy','ember'));

-- The envelope drives the visuals: keep it a JSON object of reasonable size
-- (2 minutes at 30 fps × 4 series of 0..100 is about 45 KB).
alter table public.posts
  add constraint posts_envelope_check check (
    envelope is null or (jsonb_typeof(envelope) = 'object' and pg_column_size(envelope) < 120000));

-- Feed cards and the player need to know how a post looks and sounds.
create or replace view public.post_feed with (security_invoker = true) as
select p.id, p.community_id, p.author_id, p.title, p.audio_path, p.duration_ms, p.waveform,
       p.moderation_status, p.created_at,
       a.handle::text     as author_handle,
       a.avatar_url       as author_avatar_url,
       c.name::text       as community_name,
       c.icon_url         as community_icon_url,
       coalesce(s.reactions, 0) as reactions,
       coalesce(s.comments, 0)  as comments,
       p.effect,
       p.visual_style,
       p.visual_palette
  from public.posts p
  join public.communities c on c.id = p.community_id
  left join public.profiles a on a.id = p.author_id
  left join public.post_stats s on s.post_id = p.id;
