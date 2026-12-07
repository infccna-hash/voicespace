-- Storage. Every object lives under "<uploader uid>/..." so account deletion can find it.
-- Audio buckets are private: reading needs a signed URL, and creating one requires the
-- SELECT policy below, which defers to the RLS on posts / comments / messages.
-- Avatars and community icons are public images.

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
  ('post-audio',      'post-audio',      false, 5242880, array['audio/mp4','audio/m4a','audio/aac']),
  ('comment-audio',   'comment-audio',   false, 2621440, array['audio/mp4','audio/m4a','audio/aac']),
  ('message-audio',   'message-audio',   false, 2621440, array['audio/mp4','audio/m4a','audio/aac']),
  ('avatars',         'avatars',         true,  1048576, array['image/jpeg','image/png','image/webp']),
  ('community-icons', 'community-icons', true,  1048576, array['image/jpeg','image/png','image/webp'])
on conflict (id) do nothing;

-- Uploads: only into your own folder.
create policy "upload to own folder"
  on storage.objects for insert to authenticated
  with check (
    bucket_id in ('post-audio','comment-audio','message-audio','avatars','community-icons')
    and (storage.foldername(name))[1] = auth.uid()::text
  );

create policy "replace own files"
  on storage.objects for update to authenticated
  using (bucket_id in ('avatars','community-icons') and (storage.foldername(name))[1] = auth.uid()::text);

create policy "delete own files"
  on storage.objects for delete to authenticated
  using ((storage.foldername(name))[1] = auth.uid()::text);

-- Reads.
create policy "read own audio"
  on storage.objects for select to authenticated
  using (bucket_id in ('post-audio','comment-audio','message-audio')
         and (storage.foldername(name))[1] = auth.uid()::text);

create policy "read audio of visible posts"
  on storage.objects for select to authenticated
  using (bucket_id = 'post-audio'
         and exists (select 1 from public.posts p where p.audio_path = objects.name));

create policy "read audio of visible comments"
  on storage.objects for select to authenticated
  using (bucket_id = 'comment-audio'
         and exists (select 1 from public.comments c where c.audio_path = objects.name));

create policy "read audio of own conversations"
  on storage.objects for select to authenticated
  using (bucket_id = 'message-audio'
         and exists (select 1 from public.messages m where m.audio_path = objects.name));

create index if not exists posts_audio_path_idx on public.posts (audio_path);
create index if not exists comments_audio_path_idx on public.comments (audio_path);
create index if not exists messages_audio_path_idx on public.messages (audio_path);
