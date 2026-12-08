# VoiceSpace — Product & Technical Spec (v0.2)

Working name. A voice-first social app: people share ideas by voice in topic communities, reply by voice, chat by voice messages, and shape their sound like a sound engineer — clean it, disguise it, add music and effects — before posting.

**Target market:** United States and United Kingdom first. **UI language:** English. **Platform:** Android first (iOS later). **Code:** GitHub `infccna-hash/voicespace`. [`STATUS.md`](STATUS.md) is the source of truth for what is built; this file is the source of truth for what should be built.

**Changes in v0.2 (8 Dec 2026):** reflects the build so far (Rift design, 12 sound looks, generated sound library, file upload, sound-fingerprint feed, Drive mode); sections reordered; new rules for copyright on uploads, report abuse, minors' safety, anonymity checks and Drive mode; transcription moved to a self-hosted server; new prioritised backlog (§10).

**Legend:** ✅ built · 🟡 partly built · ⏳ not built yet.

---

## 1. Core concept

Everything is spoken, nothing is typed (except names, titles and search).

- **Voice posts** — record (or upload) an idea, shape the sound, publish it to a community.
- **Sound shaping** — from one-tap looks to a full mixing table with auto-ducking music, effects and ambience.
- **Visuals** — the poster picks how their voice looks while it plays.
- **Voice comments, sound reactions, voice chat** (messages, not live calls).
- **Communities** — topic spaces people join.
- **For You** — a feed that learns what each person likes to hear.

## 2. Features

### 2.1 Accounts ✅
- Email + password, Google sign-in, sign out, password reset. Email links return to the app via `voicespace://login-callback`.
- Pseudonymous: handle + avatar; real name never shown.
- Age gate: 13+ only (see §2.14 for under-18 rules, §8 for law).
- Profile: handle, avatar, bio, communities, posts, follower counts.
- In-app account deletion and Download my data.

### 2.2 Communities ✅
- Search by name/category, join, leave, create (name, description, category, icon).
- Roles: owner, moderator, member. Owners/mods can ban members and change roles.
- Community feed (New / Top).
- Empty, abandoned communities are cleaned up automatically.

### 2.3 Visual identity: "Rift" ✅
- "From another dimension": dark space background, glowing violet / cyan / magenta accents.
- Fonts: Unbounded (headings) + Inter (text).
- App icon and logo; welcome screen with a breathing logo.
- Floating bottom menu with a glowing centre Record button.
- Community icons generated in the Rift style.
- Keep contrast at WCAG AA for all text, even on glowing elements (check in §2.15 polish).

### 2.4 Recording & upload ✅ / 🟡
- Record with live waveform and timer, or upload a file (MP3, M4A, WAV, OGG, FLAC).
- Limits: post 2 min, comment 60 s, chat message 60 s.
- Trim start/end, preview before publishing.
- Output: AAC in .m4a, 48 kHz mono, ~64 kbps.
- ⏳ **Rights confirmation on upload:** before an uploaded file can be posted, the user ticks "This is my own recording / I have the rights to it". Store the confirmation with the post.
- ⏳ Uploaded files go through exactly the same processing and anonymity rules as recordings (§2.5.8).

### 2.5 Sound shaping (Studio)

Design rule: pro results, simple controls. Four levels of depth:

1. **Magic** ⏳ — one button: "Make it sound pro" (clean-up + levelling + light compression + loudness).
2. **Sound looks** ✅ — swipe left/right through 12 looks, heard instantly on a loop: Clear, Other dimension, Deep space, Warm studio, Concert hall, Radio, Robot, Giant, Tiny, Canyon, On the phone, Anonymous.
3. **Scenes** ⏳ — one-tap presets that set look + music + ducking + ambience + visual together (§2.5.7).
4. **Studio** 🟡 — the mixing table for full control.

Plain-English control names ("Warmth", "Punch", "Room size") in the main UI; real values (dB, ms) only in an "Advanced" drawer.

Side buttons on the recorder: background music, sound effects, colours/visual, trim, Studio ✅.

#### 2.5.1 Mixing table 🟡
- ✅ Faders for voice, background and effects lanes, with Mute and Solo.
- ⏳ Add an Ambience lane (separate from background music).
- ⏳ Pan per lane.
- ⏳ Per-lane effect chain (currently effects apply to the voice only).
- ⏳ Timeline with waveforms: pinch-zoom, drag clips, split, delete, fade handles at clip edges; voice lane can hold several takes.
- ⏳ Unlimited undo/redo.
- ⏳ Master always on: loudness to about -16 LUFS + true-peak limiter.
- Non-destructive: the project is a small JSON (lanes, clips, settings, automation); preview runs live; Publish renders the final .m4a.

#### 2.5.2 Auto-ducking — the "radio" behaviour ⏳ (top priority)
Music drops while the person talks and rises back in the pauses.
- Driven by voice-activity detection on the voice lane and computed from where speech actually is, so it stays correct after trims and edits.
- Simple controls: **Ducking** on/off (on by default whenever music is added), **How much** (default about -15 dB under speech), **How fast** (Smooth / Normal / Snappy).
- Advanced values: depth -6 to -24 dB; fade down ~150 ms; hold ~300 ms (no pumping between words); fade up ~600–800 ms.
- Intro/outro: music full at the start, dips at the first word; rises after the last word, then fades out.
- Swell: in pauses longer than ~1.5 s, music comes up fully.
- Same sidechain ducks the Ambience lane, optionally the Sound FX lane.
- Show the ducking curve on the music lane so users can see it working.

#### 2.5.3 Voice polish 🟡
- ✅ Noise reduction, rumble filter, de-esser, volume levelling.
- ✅ Tone sliders: Bass, Warmth, Clarity, Air.
- ⏳ Punch (one-knob compressor).
- ⏳ Breath reduce.
- ⏳ Tighten pauses: cap silences at a length the user picks.
- ⏳ Remove filler words ("um", "uh") — needs transcription (§2.11).
- ⏳ Studio Voice (later, server-side AI): regenerate a "studio mic" version; intensity slider.

#### 2.5.4 Voice character & effects 🟡
- ✅ Spaces: Room, Hall, Cathedral, Dimension. ⏳ Add Studio, Cave, Stadium, Bathroom + "Room size" slider.
- ✅ Character looks: Robot, Giant, Tiny, Radio, On the phone, Canyon, Anonymous (via the 12 looks).
- ⏳ Pitch (± semitones) and Formant (voice size) sliders.
- ⏳ Echo/Delay with amount + time.
- ⏳ More characters: Megaphone, Walkie-talkie, Old record, Underwater, Bitcrush (8-bit).
- ⏳ Auto-tune (key + strength), Harmony, Doubler.
- ⏳ Speed 0.75×–1.5× without pitch change.
- ⏳ Reverse a selection, Tape stop (also a censor sound).
- ⏳ Live monitoring in headphones while recording (needs low-latency engine, §2.5.9).

#### 2.5.5 Music & beds 🟡
- ✅ 10 backgrounds made by the app's own sound generator (no copyright issues).
- ✅ Upload your own background sound.
- ⏳ Rights confirmation on background uploads (same as §2.4).
- ⏳ Browse by mood: Chill, Hype, Emotional, Dark, Funny, Cinematic.
- ⏳ Auto-loop/trim to the voice length, fade in/out.
- **Copyright rule:** no commercial songs. Library or own original audio only. ⏳ Later: audio fingerprinting on uploads before publishing.
- ⏳ Later: AI-generated music from a mood/description, sized to the clip.

#### 2.5.6 Sound FX & ambience 🟡
- ✅ 12 generated sound effects.
- ⏳ **Soundboard pads:** 12-pad grid, tap during recording to fire sounds live, or drop them on the timeline after. Users choose which sounds sit on their pads.
- ⏳ **Ambience beds:** Rain, Café, City, Forest, Ocean, Fireplace, Night crickets, Space hum — looped, ducked automatically.
- ⏳ Spatial / 8D movement for headphones.

#### 2.5.7 Scenes ⏳
Each Scene sets look + tone + music mood + ducking + ambience + visual together; everything stays tweakable. Built on top of the 12 looks.

| Scene | What it sets |
|---|---|
| Radio Host | Radio look, Punch, hype bed with ducking + swell, Bars visual |
| Late-Night Podcast | Warm studio look, soft chill bed, Aurora visual |
| Storyteller | Clear look, cinematic bed, Concert hall space, rain ambience, Orb visual |
| Anonymous Confession | Anonymous look (locked), dark ambient bed, Particles visual |
| Hype | Clear look, Punch, hype bed, airhorn pad ready, Neon Wave visual |
| Comedy | Clear look, rimshot + laugh pads ready, no music, Circle Pulse visual |
| Other Dimension | Other dimension look, Dimension space, Space hum ambience, Rift visual |
| Whisper ASMR | Clean only, no compression, no music, Minimal visual |

#### 2.5.8 Anonymity rules ⏳ (verify)
Must be checked and covered by tests:
- The raw recording/upload exists only on the device while editing and is deleted after publishing (and after a cancelled draft is discarded).
- Only the rendered mix is uploaded; no raw file in storage, cache or logs.
- A post published with Anonymous can't have the effect removed by a later edit; re-editing starts from the rendered file.
- Anonymous applies to uploaded files exactly as to recordings.
- Metadata from uploaded files (ID3 tags, device info) is stripped.
- UI says plainly that disguise reduces recognisability but doesn't guarantee anonymity.

#### 2.5.9 Audio engine
- Oboe (C++) for low-latency recording/playback and live monitoring.
- DSP: own EQ/compressor/gate/delay/filters + SoundTouch (pitch/time-stretch) + Freeverb-style reverb + DeepFilterNet or RNNoise for noise removal.
- Alternative: Superpowered SDK (commercial licence) — pitch/time-stretch, reverb, compressor/ducking, pitch correction in one optimised library. Decide before building live monitoring and auto-tune.
- No GPL libraries in the closed-source app.
- Preview and final render use the same effect chain.

### 2.6 Visual effects for playback ✅
- 9 visual styles, 6 colour sets, chosen by the poster with live preview.
- Animated live on the listener's phone from a stored amplitude envelope synced to playback (no video rendering, no microphone permission for listeners).
- ⏳ Respect the system "remove animations" setting (fall back to a minimal style).
- ⏳ Visuals inside comment and chat bubbles (small).

### 2.7 Listening & feeds ✅ / 🟡
- ✅ Full-screen vertical swipe feed with visuals; posts auto-play one after another, including with the screen off.
- ✅ Car/headset buttons, mini player, media notification.
- ✅ Tabs: For You, Following, Communities.
- ✅ Long-press: Not interested, Report. ⏳ "Show less from this community".
- ⏳ Playback speed 1× / 1.5× / 2×.
- ⏳ Captions under the player (needs §2.11).

#### 2.7.1 Drive mode 🟡
- ✅ Big buttons, non-stop For You, screen stays on.
- ⏳ Playback only: no recording, no chat, no typing while in Drive mode. Reactions only through one large button.
- ⏳ Show a one-time notice: "Don't use your phone while driving. Use Android Auto or set it up before you go."
- ⏳ Long term: Android Auto media app (§10), which is the proper, Google-approved way to show audio apps on a car screen.

### 2.8 Recommendation algorithm (For You) 🟡

**v1 — built ✅**
- Signals: finishes, skips, replays (plus reactions, comments, follows).
- Sound fingerprint: 12 numbers per post describing how it sounds (energy, deep/bright voice, pace, music, effects, echo).
- Weights favourite communities and people, freshness, how much others like a post, plus some discovery.
- Settings: personalisation off, reset recommendations.

**v2 — ⏳ after transcription (§2.11)**
- Topic understanding: a text embedding of each transcript (pgvector) + topic tags.
- User interest vector = what they listen to (sound fingerprint) + what it's about (topics), recent activity weighted more (~14-day decay).
- Two stages: candidates (~500) from interest-vector neighbours, communities, follows, trending, fresh posts → ranking on predicted listen-through and engagement.
- Diversity: max 2 in a row from the same author or community. Exploration: ~15% of slots outside usual interests.
- Cold start: onboarding communities + trending; new posts shown to a small matching test audience first.

**Safety rules (all versions)**
- Only recommend posts with `moderation_status = ok`; never blocked/muted users or communities.
- Down-rank authors with upheld reports.
- ⏳ Under-18 users: no recommendations from communities marked 18+ (§2.14).

### 2.9 Comments, reactions, follows ✅
- Voice comments with one level of replies.
- Six sound reactions: 👏 😂 😮 👍 ❤️ 🔥.
- Follow people.

### 2.10 Voice chat ✅
- 1:1 and groups up to 10, live delivery, Sent and Played marks, unread badge.
- Message requests from non-followers: accept, decline, block.
- ⏳ Push notifications (§2.12).

### 2.11 Transcription ⏳ (unlocks moderation, captions, search, feed v2, filler removal)
- Self-host **faster-whisper** on a VPS instead of a paid service:
  - Worker pulls new posts/comments from a queue (Postgres table or Supabase webhook → worker).
  - Model size small or medium English; CPU is fine for 2-minute clips at launch volume, GPU later if needed.
  - Writes transcript + word timings back to the post.
- Then: text moderation on the transcript, captions under the player, search by words, topic embeddings for the feed.
- Chat messages are not transcribed by default (privacy); only if reported.

### 2.12 Notifications ⏳
- Firebase Cloud Messaging (free): new message, comment on your post, reply, reactions (batched).

### 2.13 Safety & moderation 🟡
- ✅ Report posts, comments, messages, people; block; mute community; Not interested.
- ✅ Moderator reports screen (Remove / Keep).
- ✅ Auto-hide pending review after 3 reports. ⏳ Make it abuse-resistant:
  - Weight each report by the reporter's trust: account age, past reports that were upheld vs dismissed. Hide when the weighted score passes a threshold, not at a raw count of 3.
  - Ignore reports from accounts younger than ~24 h, and from accounts the author has blocked.
  - Rate-limit reports per user per hour.
  - Users who repeatedly file rejected reports lose report weight.
- ⏳ Copyright report reason + a takedown flow (DMCA-style notice form, counter-notice).
- ⏳ Automatic moderation from transcripts (§2.11): high-confidence violations hidden automatically, the rest queued for review. Until it exists, posts are auto-approved — acceptable for private testing only, not for public launch.
- ⏳ Rate limits on posting, commenting and messaging (spam).
- ⏳ Moderator action log.

### 2.14 Under-18 safety rules ⏳
Users aged 13–17 (from the age gate):
- Can't receive message requests from people they don't follow; only mutual follows can start a chat.
- Profiles are not discoverable in search by adults they don't follow.
- Can't join or be recommended communities marked 18+ (owners mark them; mods can't post adult content in unmarked ones).
- Can't use Drive mode.
- Default notifications off at night (22:00–07:00 local).
- Store only the age band (13–17 / 18+), not the full birth date.

### 2.15 Polish ⏳
- Offline caching of recently played posts, error and empty states, accessibility (TalkBack labels, contrast, font scaling), performance after phone tests.

## 3. Out of scope for MVP
- Live audio rooms / calls
- iOS app, web app
- Monetisation
- Languages other than English
- Video or images in posts

## 4. Tech stack

### Android app
- Kotlin + Jetpack Compose, Material 3 (Rift theme), MVVM, single-activity, Navigation Compose, Hilt, Coroutines/Flow, Room cache.
- Playback: Media3 (ExoPlayer) + MediaSession.
- Audio: see §2.5.9.
- Min SDK 26.

### Backend
- Supabase: Auth, Postgres + RLS on every table, private Storage with signed URLs, Realtime (chat), Edge Functions.
- Transcription worker: faster-whisper on a VPS (§2.11).
- Push: Firebase Cloud Messaging.

## 5. Data model (Postgres)

Migrations live in `supabase/migrations/` (11 so far, combined in `supabase/all_in_one.sql`). Core tables:
- profiles, communities, community_members, follows, blocks, reports
- posts, comments, reactions, interactions, post_stats
- conversations, conversation_members, messages

Additions needed (⏳):
```
posts.rights_confirmed      bool          — upload rights tick (§2.4)
posts.transcript            text, words jsonb (timings)
posts.embedding             vector(…)     — feed v2
profiles.age_band           '13_17' | '18_plus'   (§2.14)
communities.is_adult        bool
reports.weight              numeric       — weighted reporting (§2.13)
profiles.report_trust       numeric
moderation_log              id, moderator_id, action, target_type, target_id, reason, created_at
transcription_jobs          id, target_type, target_id, status, attempts, created_at
push_tokens                 user_id, token, platform, updated_at
```

## 6. Screens
- Onboarding: welcome → age gate → sign up/in → handle & avatar → pick communities ✅
- Home: For You · Following · Communities ✅; Drive mode ✅
- Discover communities ✅ · Community page ✅ · Create community ✅
- Recorder: record or upload → swipe sound looks → side buttons (music, effects, colours, trim, Studio) ✅ → ⏳ Magic / Scenes / pads → title & community → post ✅
- Studio mixing table 🟡
- Post detail: player, reactions, comments ✅, captions ⏳
- Chats list ✅ · Conversation ✅ · Message requests ✅
- Profile ✅ · Settings ✅ · Legal texts ✅ · Moderator reports ✅

## 7. Build phases — status

| Phase | Status |
|---|---|
| 1. Foundation (auth, profiles, age gate, communities, schema + RLS) | ✅ |
| 2. Record & post, feeds, background playback | ✅ |
| 3a. Sound looks, voice polish, spaces, generated library, visuals | ✅ |
| 3b. Auto-ducking, Magic, Scenes, pads, ambience lane, timeline, undo | ⏳ next |
| 3c. Pitch/formant, more effects, speed, live monitoring, engine decision | ⏳ |
| 4. Comments, reactions, follows | ✅ |
| 5. For You v1 | ✅ — v2 waits for transcription |
| 6. Chat | ✅ — push pending |
| 7. Safety | 🟡 — see §2.13, §2.14, §2.11 |
| 8. Polish & release | ⏳ |

## 8. Legal & policy (US/UK) — checklist, not legal advice
- **COPPA (US):** 13+ only; don't store data from users who fail the age gate.
- **UK Online Safety Act:** illegal-content and children's risk assessments; effective reporting and complaints; moderation proportionate to risk; extra protections for under-18s (§2.14).
- **UK GDPR / US state privacy laws:** voice is personal data — privacy policy, data export ✅, deletion ✅, retention rules.
- **Copyright:** rights confirmation on uploads, copyright report reason, DMCA-style takedown process with a designated agent.
- **Google Play:** UGC rules (reporting, blocking, moderation, terms) ✅/🟡; in-app account deletion ✅; data safety form; Android Auto quality rules if added.
- Legal texts are drafts in `app/src/main/assets/legal/` — fill in company details and have a lawyer review before launch.

## 9. Instructions for the builder (Claude Code)
- Read this file and STATUS.md first. Work from §10 in order unless told otherwise.
- After each change: `./gradlew assembleDebug`, run app tests and database tests, `adb install -r`, check `adb logcat`.
- Every feature marked ⏳ in a safety section (§2.5.8, §2.13, §2.14) needs tests, not just UI.
- Secrets stay out of git (`local.properties`, `.env.example`).
- Migrations in `supabase/migrations/`, also appended to `supabase/all_in_one.sql`.
- Update STATUS.md at the end of every session.

## 10. Prioritised backlog
1. Auto-ducking (§2.5.2) + Magic + Scenes (§2.5.7) + soundboard pads + Ambience lane.
2. Anonymity checks (§2.5.8) and upload rights confirmation (§2.4) — small, important.
3. Abuse-resistant reporting and rate limits (§2.13).
4. Under-18 rules (§2.14).
5. Firebase push (§2.12).
6. Transcription worker on a VPS (§2.11) → transcript moderation, captions, search.
7. Studio timeline + undo, then pitch/formant, more effects, speed (§2.5.1, §2.5.4).
8. For You v2 with topics (§2.8).
9. Drive mode limits now (§2.7.1); Android Auto later.
10. Polish & Play Store release (§2.15, §8).
