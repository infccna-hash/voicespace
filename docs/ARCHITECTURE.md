# VoiceSpace: How it's put together

*Updated: 8 December 2026. For newcomers. It describes what the code does today; what should be
built is in [`SPEC.md`](SPEC.md), and what is built is in [`CHECKLIST.md`](CHECKLIST.md).*

## 1. The big picture

- **Android app**: Kotlin, Jetpack Compose, Hilt, one activity. Min SDK 26, target SDK 36.
- **Backend**: Supabase (sign-in, Postgres with Row Level Security on every table, private
  storage for audio, Realtime for chat, one Edge Function for account deletion).
- **All sound work happens on the phone.** The app records, cleans, shapes and mixes the voice
  itself (pure Kotlin, no outside audio libraries), then uploads only the finished clip.
- Audio inside the app is always **48 kHz mono**. A 2-minute clip is about 23 MB as float
  samples, so the code avoids keeping extra full-length copies.

```
record / upload ─► RecordViewModel ─► VoiceProcessor (clean-up → colour → space → finish)
                        │                         │
                        │                    LoopPlayer (preview on a loop)
                        ▼
                  publish: AacEncoder ─► Supabase storage + posts row
                                                 │
feeds (PostRepository) ─► PlayerController ─► PlaybackService (ExoPlayer) ─► speaker / car / headset
                                 └─► visual envelope ─► VoiceVisual on screen
```

## 2. App packages

All under `app/src/main/java/app/voicespace/`.

| Package | What it holds |
|---|---|
| (top level) | `VoiceSpaceApp` (Hilt application), `MainActivity` (the single activity; receives `voicespace://login-callback` links) |
| `core/` | `AppConfig` (Supabase URL/key and Google client ID from `local.properties` via BuildConfig), `SupabaseModule` (the Supabase client: Auth, Postgrest, Storage, Functions, Realtime), `Errors` (`safeCall` and plain error messages) |
| `domain/` | Pure rules with no Android code: `Validation` (age gate, handle and community rules, matching the SQL checks) and `Formatters` (durations, "2h ago") |
| `data/` | Talking to Supabase: `SessionManager` (which screen the app should be in), `Models`, `ImageUploader`, and one repository per area: `auth/`, `community/`, `profile/`, `post/`, `social/` (reactions, comments, follows, blocks, reports, moderation, data export), `chat/`. `local/AgeGateStore` remembers a failed age check on the phone |
| `audio/` | Recording, decoding, encoding, preview players, the sound library, the visual envelope and the sound fingerprint. `audio/dsp/` holds the sound processing (see §3) |
| `player/` | `PlaybackService` (background player) and `PlayerController` (the app's single entry point to playback) |
| `ui/` | Compose screens by feature: `onboarding/`, `home/`, `feed/`, `record/` (posting screen and Studio), `drive/`, `communities/`, `profile/`, `settings/`, `social/` (post panel, comments, report and block dialogs, small voice clips), `chat/`, `legal/`, `visual/` (the moving visuals), `theme/` and `common/` (Rift colours, fonts, icons and shared pieces), `main/` (bottom bar and navigation), `session/`, and `AppRoot` |

### Start-up and navigation

1. `MainActivity` shows `AppRoot`, which follows `SessionManager.state`: Loading, Not configured
   (no Supabase keys), Age blocked, Signed out, Needs age confirmation, Needs profile, Needs
   communities, Ready, or Error.
2. `SessionManager` only reacts to **who** is signed in. Login token renewals (when the app comes
   back to the front, and about every hour) are ignored, so they no longer rebuild the app or
   lose an unfinished recording. Signing out (or the account being deleted) also deletes any
   unfinished post's draft (§3.7), and whenever someone is signed in (app start or sign-in) an
   old or other account's draft is dropped. A renewal that fails while offline still counts as
   the person who was signed in; if the app opens offline with an expired login and nobody
   signed in yet this run, it shows "You're offline" rather than the sign-in screen. If the profile is
   missing, it asks the auth server whether the account still exists and signs out locally if
   not.
3. Before Ready, `OnboardingFlow` runs (welcome, age gate, sign in, handle and avatar, pick
   communities). When Ready, `MainScaffold` shows the bottom bar (Home, Discover, Record, Chats,
   Profile) and a `NavHost` with every other screen (community, members, settings, Drive mode,
   conversation, moderator reports, legal texts…).
4. Screens that need the whole screen (the posting screen while editing, the swipe feed, Drive
   mode) hide the bottom bar through `Chrome.hideBottomBar` and hide the mini player through
   `PlayerController.enterImmersive()`.

## 3. Audio: recording → processing → publishing

### 3.1 Getting the sound in

- `VoiceRecorder` records 16-bit mono PCM at 48 kHz **into memory** (it writes nothing itself; the
  posting screen's draft is separate, §3.7), up to the limit it's given (posts 2 min, comments
  and chat messages 60 s), and reports the live level.
- `AudioDecoder` turns a picked file (MP3, M4A, WAV, OGG, FLAC; any rate, mono or stereo) into
  48 kHz mono float samples, decoding only the first part it needs (2 minutes for a post or a
  background). Bundled sounds go through the same decoder.
- `ui/record/AudioPicker` asks once per screen "Only sounds you may share" before opening the
  file picker. Nothing about that answer is stored.
- `RecordViewModel` keeps the raw recording as `pcm` in memory and drops it after posting or
  discarding. A private copy is also kept on the phone as a draft while you edit (§3.7).

### 3.2 What the person chooses: `AudioSettings`

One small settings object (`audio/dsp/VoiceProcessor.kt`) holds everything: clean-up, voice
effect, tone (EQ), space (echo), placed sounds, music bed, ambience bed, mixing table, ducking and
Punch. The posting screen changes it in a few ways:

- **Looks** (`ui/record/SoundLooks.kt`): 12 presets, each a voice effect + space + tone + visual.
- **Scenes** (`ui/record/Scenes.kt`): 8 presets on top of a look that also set Punch, music,
  ambience, ducking, pads and visual.
- **Magic / "Pro sound"** (`Magic` in `Scenes.kt`): full clean-up, levelling and Punch 0.5. On by
  default for every new clip.
- **The swipe row** (`ui/record/SoundChoice.kt`): the 8 Scenes followed by the 12 Looks. Swiping
  off a scene restores the music and polish from before it, but changes the person made
  themself during the scene (music, ambience, ducking, Punch, clean-up, volumes) are kept. A
  scene's own pads lead the soundboard for that session only and are never saved.

### 3.3 The processing chain: `VoiceProcessor`

Four steps, each a plain function on float samples, so each result can be kept and reused:

1. **cleanUp**: rumble filter (two 80 Hz high-pass filters, 24 dB per octave), then noise
   reduction (`NoiseSuppressor`: spectral gating, Off / Light / Medium / Strong). The slow step.
2. **colour**: voice effect (`VoiceEffects`: Deep, High, Robot, Echo, Radio, Telephone,
   Anonymous; pitch work in `PitchShifter`), then tone (`EqSettings`: Bass, Warmth, Clarity,
   Air, ±12 dB), then the de-esser (`DeEsser`).
3. **space**: Freeverb-style reverb (`Reverb`: Room, Hall, Cathedral, and Dimension, a
   shimmering echo). Echo tails never make the clip longer than 2 minutes.
4. **finish**:
   1. Punch (`Compressor.punch`, one knob) if it's on.
   2. One buffer is made for the whole mix, with room for the radio intro and outro (with
      music and ducking on: 1.2 s of music before the voice and up to 3 s after it).
   3. The voice is written into it after the intro, levelled to -16 LUFS on the way
      (`Loudness.normaliseGain`, at most +20 dB of boost) and peak-limited, if "Even out the
      volume" is on.
   4. Ducking curve (`Ducking.curve`) worked out from the voice itself, before its fader.
   5. Voice fader, then the lanes are added in place: music (full dip), ambience (gentler dip),
      placed sound effects (ducked only if chosen). Beds loop, fade in over 0.25 s and fade out
      over 0.5 s (1.5 s with the outro).
   6. Peak limiter at -1 dBFS with a 5 ms look-ahead (`Loudness.limit`). Always on.

The steps never change their input, so cached results stay valid. finish makes just one buffer
for the whole mix (plus Punch's copy when Punch is on).

**Ducking** (`audio/dsp/Ducking.kt`): finds speech in 10 ms frames (loudness well above the noise
floor; blips under 40 ms ignored), fills short pauses so the music doesn't pump between words,
holds after speech and dips a little *before* it (look-ahead), then smooths the gain in dB: quick
down, slow up. Speeds: Smooth / Normal / Snappy (Normal: down 150 ms, hold 250 ms, up 500 ms,
swell after 700 ms). Depth -6 to -24 dB, default -12 dB. The mix reads the 10 ms curve directly,
so no per-sample gain buffer is needed. For the pink line on screen, `VoiceProcessor.duckCurve`
works out the same curve from the cleaned voice, shifted by the intro, without copying it.

**Loudness** (`audio/dsp/Loudness.kt`): ITU-R BS.1770 integrated loudness, worked out step by step
without copying the clip.

### 3.4 Caches in `RecordViewModel`

So that one change only redoes the steps after it:

1. `cleanedCache` (keyed by trim, rumble and noise level). Kept as long as possible.
2. `colouredCache` (adds effect, tone, de-esser). **Not kept for clips over 60 s**, to save memory.
3. `shapedCache` (adds space).
4. `finished`: whole mixes by (trim, settings), each with where the voice starts after the
   intro, so swiping back to a look is instant. Holds 6 mixes, or only 1 for clips over 30 s.
5. After each render, the looks on either side in the swipe row are prepared in the background
   (only for clips up to 30 s).

Renders run in the background with a short wait while sliders or trim handles move. A render
you've already swiped past stops before mixing. If the phone runs out of memory, the view model
frees every cache except the clean-up, tries once more, then shows a plain message instead of
crashing. When the app goes to the background, the posting screen frees what it can rebuild.

**Undo**: up to 50 snapshots of settings, placed sounds, look, scene, visual and trim. Each
control is its own step; only one continuous drag of the same slider or trim handle is merged.
The soundboard isn't undone (pad swaps are saved for good).

**Placed sounds** are stored in raw-recording time, so trimming never loses or shifts them. Pads
tapped while recording are stored the same way. A pad tapped while previewing during the music
intro or outro lands at the nearest end of the voice.

### 3.5 Hearing it before posting

- `LoopPlayer` plays the finished mix on repeat with an `AudioTrack`. A new mix is swapped in at
  the same spot with a 15 ms crossfade. It pauses when the app goes to the background.
- `PadPlayer` fires soundboard pads at once. While recording it only plays them out loud when
  headphones are connected (otherwise the microphone would pick them up).
- `PcmPreviewPlayer` is an older preview player that the posting screen no longer uses.

### 3.6 Publishing

`RecordViewModel.publish()`:

1. Stops the preview and drops the middle cache and background work to free memory.
2. Takes the finished mix. If Solo was on, it rebuilds the full mix (Solo is only for
   listening), rebuilding the voice for exactly the settings being posted: a cached voice from
   another look is never used, so the Anonymous disguise can't be lost.
3. Works out the **waveform** (100 bars), the **visual envelope** (`AudioMath.visualEnvelope`:
   overall level plus bass, mid and treble, 30 times a second, or 15 for clips over 60 s, stored
   as 0–100 numbers) and the **sound fingerprint** (`SoundFeatures`: 12 numbers for the For You
   algorithm).
4. `AacEncoder` writes AAC-LC, 48 kHz mono, 64 kbps, into a temporary `.m4a` in the app's cache.
5. `PostRepository.publish` uploads it to the private `post-audio` bucket as
   `<user id>/<post id>.m4a`, then inserts the `posts` row. If the insert fails, the uploaded file
   is deleted.
6. The temporary file is deleted. On success, the raw recording, caches and undo history are
   cleared; the soundboard pads are kept.

Voice **comments and chat messages** take a shorter path (`ui/social/VoiceClips.kt`): the default
clean-up (no effects), then AAC, then upload.

### 3.7 The draft on the phone: `DraftStore`

Android may close the app while it's in the background (screen off, another app, the file
picker). `ui/record/DraftStore.kt` keeps the unfinished post so it comes back as you left it.

1. **Where**: `noBackupFilesDir/draft/`, private to the app. That folder is never backed up, and
   backups are switched off in the manifest too. Files: `voice.pcm` (the whole raw voice,
   16-bit; the trim is saved with the choices), `music.pcm` (your own background song, 16-bit,
   if you picked one) and `state.json` (every choice: trim, scene, look, visual, sound settings
   including music, ambience and ducking, placed sounds, title, community, plus the account id
   and when it was saved). Sound files are written in 64 KB pieces through a temporary file, so
   no second full copy is held in memory.
2. **When it's written**: the voice, any song and the first choices as soon as a recording or
   upload is ready; your song and the choices again when you pick a song; the choices whenever
   the app goes to the background and just before posting.
3. **When it's brought back**: when the posting screen opens and finds a draft for the signed-in
   account, unless a new recording or upload got there first. It says "Your unfinished post is
   back, just as you left it."
4. **When it's deleted**: right after the upload succeeds (before anything else), on Retake, when
   you sign out or your account is deleted (`SessionManager`), when it's older than 3 days, and
   when it belongs to another account (deleted, never shown). Those last two are also checked
   at app start: `SessionManager` calls `DraftStore.dropIfStale`, which reads only the small
   state file. Spec §2.5.8 allows the raw recording on the device only while editing.
5. **One queue**: every draft read, write and delete, app-wide, runs on `DraftStore.io` (one at
   a time), so a save can't land after a delete. A recording that finishes after sign-out has
   no owner and writes nothing.
6. Tested by `DraftStoreTest` (7 tests).

## 4. Playback

- **`PlaybackService`** (Media3 `MediaSessionService`) owns one ExoPlayer and its MediaSession, so
  playback continues in the background, shows a media notification and answers car and headset
  buttons. It handles audio focus and pauses when headphones are unplugged.
- **`PlayerController`** (one for the whole app) talks to the service through a MediaController:
  1. **Queues**: a feed hands over its whole list (`playQueue`); posts loaded later are appended
     (`syncQueue`). ExoPlayer moves to the next post by itself, even with the screen off. When
     the queue had run dry and new posts arrive, it carries straight on.
  2. **Listening signals**: each post played is logged to `interactions` as finish (90% or
     more), replay, skip (under 3 s) or listen. For You learns from these.
  3. Speed 1× / 1.5× / 2×, seek, next, and an `immersive` counter that hides the mini player.
  4. Its state is a `StateFlow` (`ui`). Screens **collect** it (the swipe feed follows the player
     this way, and asks for more posts when the queue ends).
- **Audio links** are signed URLs to private buckets, valid for 2 hours, fetched in one batch per
  queue.
- **Visual envelope**: fetched only when a post starts playing, with one retry. If it can't be
  loaded, a rougher one is made from the post's waveform. `ui/visual/VoiceVisual` draws one of 9
  styles in one of 8 colour sets, at 60 frames a second, from the envelope at the current
  position (AGSL shaders for some styles on Android 13+). If the phone's animations are turned
  off it shows the Minimal style.
- **Feeds**: `ui/feed/FeedPager` loads pages; `ReelFeed` is the full-screen swipe feed;
  `MiniPlayer` and `NowPlaying` show what's playing elsewhere.
- **Keeping the screen on**: `ui/common/KeepScreenOn` is shared and counts who's asking, so the
  screen may sleep only when no one is. Used by the posting screen (recording, loop preview,
  uploading), `ReelFeed` (while its post plays or loads) and Drive mode.
- **Drive mode** (`ui/drive/DriveScreen.kt`): keeps the screen on, plays For You, falls back to the
  newest posts in your communities when For You is empty, loads more near the end of the queue
  and starts over when everything has been heard (or when loading more fails there).

## 5. Data layer (Supabase)

### 5.1 Repositories

| Repository | Covers |
|---|---|
| `AuthRepository`, `GoogleSignIn` | Sign up, sign in (email or Google), password reset, sign out, account deletion (calls the `delete-account` Edge Function) |
| `ProfileRepository`, `ImageUploader` | Profiles, handles, avatars and community icons (public buckets) |
| `CommunityRepository` | Search, join, leave, create, members, bans and roles |
| `PostRepository` | Feeds (`for_you`, `following_posts`, `my_communities_posts`, `community_posts`, `post_feed`), publish, delete, envelopes, audio links, listening signals, For You settings |
| `SocialRepository`, `DataExport` | Reactions, comments, follows, blocks, mutes, reports, the moderator queue, "Download my data" |
| `ChatRepository` | Conversations, messages, requests, Played marks, live updates through Realtime |

### 5.2 Safety rules in the database

1. **Row Level Security on every table.** The app uses the public (anon) key; the database decides
   what each person may read and write.
2. **Privileged actions go through `security definer` functions** that check `auth.uid()`
   themselves: confirming age, banning, changing roles, starting conversations, marking messages
   played, resolving reports. Feed functions are `security invoker`, so the normal rules apply.
3. **Storage**: everything a person uploads lives under `<their id>/`. Audio buckets
   (`post-audio`, `comment-audio`, `message-audio`) are private, and reading a file needs the same
   right as reading its post, comment or message. `avatars` and `community-icons` are public.
4. **Temporary**: new posts and comments are approved automatically (`auto_approve_content`
   triggers, migration 06) until real moderation exists. Fine for testing, not for launch.
5. Content reported by 3 or more people is hidden until a moderator decides (migration 11).

### 5.3 Migrations

In `supabase/migrations/`, applied in order. `supabase/all_in_one.sql` is all 14 files plus
`supabase/seed.sql` (starter communities) in one file, for pasting into the Supabase SQL editor.

| File | What it adds |
|---|---|
| `20261207000001_core.sql` | Profiles (made automatically at sign-up), age check, communities, members and roles, follows, blocks, reports |
| `20261207000002_content.sql` | Posts, comments, reactions, listening data, post stats |
| `20261207000003_chat.sql` | Conversations (1:1 and groups up to 10), members and requests, messages, Played marks |
| `20261207000004_storage.sql` | Audio and image buckets and their rules |
| `20261207000005_remove_abandoned_communities.sql` | A community is removed when its owner leaves nobody to inherit it |
| `20261207000006_feeds.sql` | `post_feed` view, Following and Communities feeds, temporary auto-approval |
| `20261207000007_effects.sql` | Allowed effects, styles and colour sets; visual envelope checks |
| `20261207000008_rift_style.sql` | The "rift" visual style |
| `20261207000009_for_you.sql` | Sound fingerprints, listening signals, `for_you()`, reset recommendations |
| `20261208000010_chat_list.sql` | `my_conversations()`: chat list with latest message and unread count |
| `20261208000011_moderation.sql` | Moderator reports queue, auto-hide after 3 reports |
| `20261208000012_envelope_size.sql` | Room for the visual data of 2-minute posts |
| `20261208000013_for_you_never_runs_dry.sql` | For You puts heard posts after new ones instead of leaving them out |
| `20261208000014_count_listens_after_reactions.sql` | A listen counts as a view even if you reacted or commented within the hour |

Rebuild the bundle after adding a migration (command in `CLAUDE.md`).

## 6. The sound library

- `tools/generate_sounds.py` makes every bundled sound from scratch (sine waves, filtered noise,
  envelopes; numpy and ffmpeg; fixed random seed, so the files come out the same each run). No
  outside recordings, so no copyright issues (see `LICENSES.md`).
- Output: 27 FLAC files in `app/src/main/assets/sounds/`, 48 kHz mono 16-bit: **13 effects**,
  **6 music beds** (each with a mood) and **8 ambiences**. Beds are made to loop without a gap.
- `audio/SoundLibrary.kt` lists them (the `Sound` enum: key, name, icon, kind, mood) and decodes
  each one once, then keeps it in memory.
- A person's own background sound is matched in loudness to the library (about -20 dB) and its end
  is crossfaded into its start so it loops smoothly (`VoiceProcessor.loopReady`).

## 7. Tests

| Where | What | How many |
|---|---|---|
| `app/src/test/.../audio/dsp/DspTest.kt` | Filters, loudness, limiter, noise reduction, effects, EQ, de-esser, reverb, mixing, own background loops | 28 |
| `app/src/test/.../audio/dsp/DuckingTest.kt` | Ducking, intro/outro, ambience, Punch, the display curve, levelling into the mix | 12 |
| `app/src/test/.../audio/AudioMathTest.kt` | Waveform, envelope, level meter, trim | 10 |
| `app/src/test/.../audio/SoundFeaturesTest.kt` | Sound fingerprint | 6 |
| `app/src/test/.../data/RepositoryTest.kt` | Repositories against a fake server (search, age, feeds) | 9 |
| `app/src/test/.../domain/ValidationTest.kt` | Age gate, handle and community rules | 16 |
| `app/src/test/.../domain/FormattersTest.kt` | Durations and "time ago" | 3 |
| `app/src/test/.../ui/record/SoundChoiceTest.kt` | The swipe row, Pro sound, Scenes | 4 |
| `app/src/test/.../ui/record/DraftStoreTest.kt` | The draft: comes back exactly, another account's is deleted, clearing, old or future-dated drafts deleted, app-start clean-up, no state means no draft | 7 |
| **App total** | | **95** |
| `supabase/tests/01_rls_test.sql` | Database rules: profiles, age, communities, bans, posts, feeds, chat, deletion, effects, For You, view counts, chat list, moderation. Runs in one transaction and rolls back | **80 checks** |
| `supabase/tests/02_for_you_quality.sql` | For You quality: two pretend listeners (calm and hype) take 6 rounds of 10 posts from 120, finishing what matches their taste and skipping the rest. Bar: at least 80% matches in rounds 4–6. Today: calm 50% then 100%, hype 0% then 100% from round 2 (it learns fast but shows no variety yet) | **3 checks** |

How to run (also in `CLAUDE.md`):

```bash
# App build + app tests
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
timeout 550 ./gradlew assembleDebug testDebugUnitTest --console=plain

# Database tests (local Postgres container "vs-pg" with the migrations already applied)
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/01_rls_test.sql

# For You quality (run after any change to the algorithm; must stay above its bars)
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/02_for_you_quality.sql
```

The database runs print `PASS <name>` for each check and end with `ALL RLS TESTS PASSED` and
`ALL FOR YOU QUALITY TESTS PASSED`. To set up a fresh container, see the README.
