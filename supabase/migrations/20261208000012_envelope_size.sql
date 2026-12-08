-- A 2-minute post's visual envelope (30 frames a second, 4 curves) is about 175 KB as jsonb,
-- which the old 120 KB limit rejected: posts longer than ~80 seconds couldn't be published.
begin;

alter table public.posts drop constraint if exists posts_envelope_check;
alter table public.posts add constraint posts_envelope_check check (
  envelope is null or (jsonb_typeof(envelope) = 'object' and pg_column_size(envelope) < 400000));

commit;
