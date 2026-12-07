# VoiceSpace — Product & Technical Spec (v0.1)

> Working name. A voice-first social app: people share ideas by voice in topic communities, reply by voice, chat by voice messages, and can clean up or disguise their voice before posting.

Target market: **United States and United Kingdom** first. UI language: **English**.
Platform: **Android** first (iOS later).

---

## 1. Core concept

Everything is spoken, nothing is typed (except names, titles and search).

- **Voice posts** — record an idea, process it, publish it to a community.
- **Voice filters** — clean the audio (noise removal, levelling) and optionally apply effects, including an *anonymous* voice disguise.
- **Sound effects** — add sounds from a built-in library to a recording before posting.
- **Voice comments** — reply to a post by recording.
- **Sound reactions** — react to a post with a short sound instead of a like.
- **Voice chat** — private 1:1 and small-group conversations made of voice messages (no live calls).
- **Communities** — topic spaces people join; the home feed is built from joined communities.

---

## 2. MVP feature scope

### 2.1 Accounts
- Sign up / sign in: email + password, Google sign-in.
- Pseudonymous by default: users pick a **handle** and avatar; real name is never shown.
- **Age gate at sign-up: 13+ only** (block under-13s, see §8).
- Profile: handle, avatar, short bio (text), joined communities, their posts.
- In-app **account deletion** (Google Play requirement) that removes profile, audio and messages.

### 2.2 Communities
- Browse / search communities by name and category.
- Join / leave.
- Create a community: name, description, category, icon. Creator becomes owner/moderator.
- Community page: description, member count, feed of posts (New / Top).
- Moderators can remove posts and comments and ban members from their community.

### 2.3 Recording
- Hold-to-record or tap-to-start/stop, with live waveform and timer.
- Limits: **post 2 min**, **comment 60 s**, **chat message 60 s**.
- Re-record, trim start/end, preview before publishing.
- Format: AAC in .m4a, 48 kHz mono, ~64 kbps.

### 2.4 Voice processing (on device, before upload)
**Clean-up (toggle, on by default)**
- Noise suppression
- High-pass filter (remove rumble below ~80 Hz)
- Loudness normalisation to about -16 LUFS so all posts play at similar volume

**Effects (pick one, optional)**
- Deep, High, Robot, Echo, Radio, Telephone
- **Anonymous**: pitch shift + formant shift so the voice is hard to recognise

**Rules**
- Processing happens on the phone. **Only the processed audio is uploaded; the original recording is deleted** from the device after publishing and never leaves it.
- UI must say plainly that disguise *reduces* recognisability but does not guarantee anonymity.

### 2.5 Sound effects in recordings
- Built-in library of short effects (applause, laugh, drum roll, whoosh, ding, crowd, etc.) and a few background beds (soft music, ambience).
- Insert an effect at a point on the timeline, or lay a background bed under the whole clip with a volume slider.
- Mixed on device into the final file.
- **All sounds must be original or CC0/properly licensed for commercial use** — keep a `LICENSES.md` listing the source of each.

### 2.6 Feed & playback
- Home has three tabs:
  - **For You** (default): personalised feed driven by the recommendation algorithm (§2.13).
  - **Following**: posts from people you follow, newest first.
  - **Communities**: posts from joined communities (New / Top).
- **For You is full-screen, vertical swipe**: one post per screen, auto-plays when it appears, swipe up for the next. The post's visual effect (§2.14) fills the screen while it plays.
- Following and Communities use a scrolling list of post cards: author handle + avatar, community, title (optional text, 80 chars), duration, waveform, play button, reaction counts, comment count.
- Player: play/pause, scrub, 1x / 1.5x / 2x, keeps playing in background with a media notification (visuals pause when the app is in the background).
- Long-press on a post: **Not interested**, **Show less from this community**, Report.

### 2.7 Comments
- Voice comments under a post, threaded one level deep (reply to a comment).
- Same recorder and filters as posts (sound effects optional for comments).

### 2.8 Sound reactions
- Fixed set of 6 reactions, each a short sound + icon (e.g. applause, laugh, "wow", agree, heart, fire).
- Tap to react (plays the sound once locally), tap again to remove. One reaction per user per post.
- Counts shown on the post.

### 2.9 Voice chat (messages)
- 1:1 and groups up to 10 people.
- Messages are voice clips (same recorder, clean-up + effects available).
- Realtime delivery; sent / delivered / played indicators.
- Unread badges; push notification for new messages.
- Users can only message people who follow them back or accept a message request.

### 2.10 Safety tools (required, not optional — see §8)
- Report post / comment / message / user (reason picker).
- Block user (they can't message you, you don't see their content).
- Mute community.

### 2.11 Transcription
- Every post and comment is transcribed server-side after upload.
- Used for: **moderation**, **search**, and **captions** (shown under the player for accessibility).

### 2.12 Notifications
- Push (FCM): new message, comment on your post, reply to your comment, reactions (batched).

### 2.13 Recommendation algorithm (For You feed)
Goal: the more someone scrolls, the more the feed matches what they actually listen to.

**Signals collected (per user, per post)**
- Listen-through: % of the clip played, and whether they finished it
- Quick skip: swiped away in under 3 seconds (strong negative)
- Replays, reactions, comments, shares, follows of the author after listening
- "Not interested" / "Show less" (strong negative), reports (exclude)
- Logged in batches from the app to an `interactions` table, not one request per event

**What the system knows about each post**
- Community and its category
- **Topics from the transcript**: each transcript gets a text embedding (stored with pgvector) and a few topic tags
- Author, duration, effect used, age of the post, early engagement rate

**How the feed is built (two stages)**
1. **Candidate generation** (~500 posts): nearest neighbours of the user's interest vector (pgvector), recent posts from joined communities and followed authors, currently trending posts, and a random slice of fresh posts.
2. **Ranking**: score each candidate on predicted listen-through and engagement, boosted by freshness, then re-rank for **diversity** (no more than 2 in a row from the same author or community) and **exploration** (~15% of slots go to topics outside the user's usual interests so the feed doesn't get stuck).

**User interest vector**
- Weighted average of the embeddings of posts the user listened to fully, reacted to or commented on, minus a weight for skipped / not-interested posts; recent activity counts more (decay over ~14 days).
- Recomputed by a scheduled Edge Function, plus a quick in-session adjustment in the app so the feed reacts while they scroll.

**Cold start**
- New users: communities picked during onboarding + trending posts in those categories.
- New posts: shown to a small test audience that matches their topic; posts that do well are shown more widely.

**Rollout**
- v1: rule-based scoring in SQL (signals above with hand-set weights) — enough to launch.
- v2: embeddings + interest vectors as described.
- v3 (later): a learned ranking model trained on interaction logs.

**Safety rules for the algorithm**
- Never recommend posts with `moderation_status` other than `ok`, or from blocked/muted users and communities.
- Heavily reported authors get down-ranked pending review.
- Settings include a **non-personalised feed option** and a "reset my recommendations" button (expected under the UK Online Safety Act and good practice under EU-style rules for users who travel).

### 2.14 Visual effects for playback
The person posting chooses how their voice *looks* when others play it.

- **Styles** (pick one in the recorder): Bars (equaliser), Circle Pulse, Orb, Particles, Aurora (flowing gradient), Neon Wave, Retro Oscilloscope, Minimal (plain waveform).
- **Colour theme**: 8 preset palettes, plus an optional background colour or gradient.
- Live preview in the recorder while the clip plays back.
- Also available for comments and chat messages (smaller, inside the bubble).

**How it works**
- Nothing is rendered into a video. The post stores only `visual_style`, `visual_palette`, and an **amplitude envelope** (loudness sampled ~30 times per second, plus a few frequency bands) computed on device when recording.
- The listener's app animates the visual live, synced to the playback position from ExoPlayer, using that envelope. This keeps files small and avoids the `Visualizer` API, which would require the microphone permission from listeners.
- Rendered with Compose Canvas; on Android 13+ use **AGSL shaders** for Aurora/Orb/Neon for smooth 60 fps, with a simpler Canvas fallback on older phones.
- Respect the system "remove animations" setting: show the Minimal style instead.

---

## 3. Out of scope for MVP
- Live audio rooms / calls
- iOS app
- Web app
- Monetisation (ads, subscriptions)
- Languages other than English
- Video or images in posts

---

## 4. Tech stack

### Android app
- **Kotlin + Jetpack Compose**, Material 3
- Architecture: MVVM + unidirectional data flow, single-activity, Navigation Compose
- DI: Hilt
- Async: Coroutines + Flow
- Local cache: Room
- Playback: **Media3 (ExoPlayer)** + MediaSession for background playback
- Recording: `AudioRecord` (PCM) → process → encode with `MediaCodec` to AAC/.m4a
- Audio processing:
  - Noise suppression: **RNNoise** via JNI (more consistent than the platform `NoiseSuppressor`)
  - Pitch / formant / effects: **TarsosDSP** or **SoundTouch** via JNI; echo/radio/telephone as simple DSP filters
  - Mixing sound effects: decode effect to PCM, mix into the voice buffer, then encode
- Waveforms: compute amplitude peaks on device, store ~100 samples with each clip
- Min SDK 26, target latest stable SDK

### Backend
- **Supabase**
  - Auth (email, Google)
  - Postgres for all data, with Row Level Security on every table
  - Storage for audio (private buckets, signed URLs)
  - Realtime for chat delivery
  - Edge Functions for transcription jobs, moderation and push
- Push: **Firebase Cloud Messaging**
- Transcription: Whisper (hosted API or self-hosted), triggered by an Edge Function after upload
- Moderation: run the transcript through a text moderation classifier; auto-hide high-confidence violations and queue the rest for review

---

## 5. Data model (Postgres)

```
profiles            id (= auth uid), handle (unique), avatar_url, bio, birth_year_verified bool,
                    created_at, deleted_at
communities         id, name (unique), description, category, icon_url, owner_id, created_at
community_members   community_id, user_id, role (member|moderator|owner), joined_at,
                    banned bool
posts               id, community_id, author_id, title, audio_path, duration_ms,
                    waveform jsonb, envelope jsonb, effect, visual_style, visual_palette,
                    transcript, topics text[], embedding vector(…), moderation_status
                    (pending|ok|hidden|removed), created_at
comments            id, post_id, parent_id null, author_id, audio_path, duration_ms,
                    waveform, envelope, effect, visual_style, visual_palette,
                    transcript, moderation_status, created_at
interactions        id, user_id, post_id, event (view|listen|finish|skip|replay|react|
                    comment|share|not_interested), listen_ms, created_at
user_interests      user_id, interest_vector vector(…), updated_at
user_feed_prefs     user_id, personalised bool, muted_community_ids uuid[]
post_stats          post_id, views, finishes, skips, reactions, comments,
                    score, updated_at   — maintained by triggers / scheduled job
reactions           post_id, user_id, type (applause|laugh|wow|agree|heart|fire),
                    created_at   — PK (post_id, user_id)
follows             follower_id, followee_id, created_at
conversations       id, is_group, title null, created_at
conversation_members conversation_id, user_id, last_read_at, accepted bool
messages            id, conversation_id, sender_id, audio_path, duration_ms, waveform,
                    effect, created_at, played_by jsonb
reports             id, reporter_id, target_type, target_id, reason, status, created_at
blocks              blocker_id, blocked_id, created_at
```

Storage buckets: `post-audio`, `comment-audio`, `message-audio` (all private; access through signed URLs checked against RLS rules).

---

## 6. Screens

1. Onboarding: welcome → age gate → sign up / sign in → pick handle & avatar → pick 3+ communities
2. Home feed: For You (full-screen vertical swipe with visuals) · Following · Communities
3. Discover communities (search, categories)
4. Community page
5. Create community
6. Recorder: record → trim → clean-up / voice effects → sound effects → **visual effect + colours (live preview)** → choose community & title → publish
7. Post detail: player, captions, reactions, comments, record-comment button
8. Chats list
9. Conversation: voice message bubbles with waveforms, hold-to-record bar
10. New chat / message requests
11. Profile (own and others)
12. Settings: account, privacy, blocked users, notifications, delete account
13. Report flow (bottom sheet)

Bottom navigation: Home · Discover · Record (centre button) · Chats · Profile

---

## 7. Build phases

1. **Foundation** — project setup, auth, profiles, age gate, communities (browse/join/create), Supabase schema + RLS.
2. **Record & post** — recorder, trim, upload, Following/Communities feeds, player with background playback, waveforms and amplitude envelopes.
3. **Audio & visual effects** — clean-up chain, voice effects incl. Anonymous, sound-effect library and mixing, visual styles with live preview and synced playback.
4. **Engagement** — voice comments, sound reactions, follows, interaction logging.
5. **For You feed** — full-screen swipe UI, rule-based ranking (v1), then transcript embeddings + interest vectors (v2), diversity/exploration, "not interested", non-personalised option.
6. **Chat** — conversations, realtime voice messages, read/played states, message requests, push.
7. **Safety** — transcription, captions, moderation pipeline, report/block/mute, moderator tools, account deletion.
8. **Polish & release** — offline cache, error states, accessibility, Play Store listing, privacy policy.

Note: transcription (phase 7) is needed for v2 of the feed — either move transcription earlier or ship phase 5 with v1 ranking only.

Each phase should end with the app building and running on a device.

---

## 8. Legal & policy requirements (US/UK)

- **Age**: 13+ only. Under COPPA (US), collecting data from under-13s requires verified parental consent — the age gate avoids that. Don't store a date of birth for users who fail it.
- **UK Online Safety Act**: as a user-to-user service accessible in the UK, the app needs illegal-content and children's risk assessments, effective reporting and complaint tools, and content moderation proportionate to risk.
- **UK GDPR / US state privacy laws**: voice recordings are personal data. Need a privacy policy, data export on request, deletion on request, and clear retention rules.
- **Google Play UGC policy**: in-app reporting, blocking, moderation and terms of use are required for approval; in-app account deletion is required.
- Get a lawyer to review terms, privacy policy and the risk assessments before launch — this section is a checklist, not legal advice.

---

## 9. Instructions for the builder (Claude Code)

- Work phase by phase from §7; don't start a phase until the previous one builds and runs.
- After each change, run `./gradlew assembleDebug` and fix all errors and warnings that matter.
- Install on a connected device with `adb install -r` and check `adb logcat` for crashes.
- Keep secrets (Supabase URL/key, FCM config) out of git — use `local.properties` and a `.env.example`.
- Put SQL migrations under `supabase/migrations/` and Edge Functions under `supabase/functions/`.
- Write unit tests for the audio processing chain (input/output length, levels, no clipping) and for repositories.
