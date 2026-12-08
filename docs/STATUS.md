# VoiceSpace: Project Status

*Updated: 8 December 2026*

All the code is on GitHub (`infccna-hash/voicespace`). The latest phone app is `~/VoiceSpace.apk`.

Automated checks: the app builds, and the 95 app tests, 80 database checks and the For You quality
test pass.

Checked on your phone so far: signing in, recording and posting a short post, swiping through the
sound looks, playing posts in the feed, uploading a sound file, opening Drive mode, and opening the
Music and Pads sheets. Everything else, including today's fixes and review fixes, still needs a
try on the phone.

Feature by feature (built, auto-tested, checked on phone): [`CHECKLIST.md`](CHECKLIST.md).
What changed when: [`CHANGELOG.md`](CHANGELOG.md).

---

## ✅ Built

### 1. Accounts and setup
- Sign up with email or Google, sign in and out, reset your password
- Age check (13+ only)
- Pick a handle, an avatar, and the communities you like
- Edit profile, delete account from inside the app

### 2. Communities
- Search by category, join, leave, create your own
- Members list; owners and moderators can ban members and change roles
- Each community gets an icon drawn in the app's style

### 3. Design: "from another dimension"
- Rift look: dark space colours, glowing violet, cyan and magenta, new fonts (Unbounded + Inter)
- One icon family everywhere: rounded line icons lit with the Rift gradient (no emoji)
- New app icon and logo, welcome screen with a "breathing" logo
- Floating bottom menu with a glowing record button

### 4. Posting, TikTok-style
- Record, or upload a sound file (MP3, M4A, WAV, OGG, FLAC), up to 2 minutes
- **One swipe row**, heard straight away on the loop: first the 8 **Scenes** (Radio Host,
  Late-Night Podcast, Storyteller, Anonymous Confession, Hype, Comedy, Other Dimension,
  Whisper ASMR: voice + music + ambience + pads + visual in one), then the 12 **Voices**
  (Clear, Other dimension, Deep space, Warm studio, Concert hall, Radio, Robot, Giant, Tiny,
  Canyon, On the phone, Anonymous). Swiping off a scene takes away what the scene added and
  keeps your own changes (your music, clean-up, Pro sound, ducking, volumes).
- Top: **Pro sound** switch (clean-up, even volume and Punch; on by default) and **Undo**
- Four buttons on the right: **Music**, **Pads**, **Trim**, **More** (visual colours and the Studio)
- A "Mixing…" sign while the sound is being reworked
- **Radio ducking**: the music dips while you talk and comes back up when you pause. With music,
  there's a short music intro before you start and an outro after your last word (music rises,
  then fades out). On by default; "How much", "How fast" (Smooth / Normal / Snappy), intro/outro
  on or off; the curve is drawn under your voice, in the posting screen and in the Studio.
  Ambience dips too, more gently.
- **Soundboard**: 12 pads. Tap them while recording (they land where you hit them) or while
  previewing. Long-press a pad to swap its sound. While recording without headphones they're
  silent and don't vibrate (so the mic doesn't catch them): the pad flashes, a count shows how
  many you've added, and you hear them when you play it back. The bottom menu is hidden while
  recording, and Back does nothing while a post uploads
- **Ambience** lane: Rain, Café, City, Night crickets, Ocean, Fireplace, Forest wind, Space hum
- **Studio** (sections open one at a time; music is chosen only under Music):
  - mixing table: voice, music, ambience and effects faders, with Mute and Solo
  - Punch (one-knob compressor)
  - noise reduction, rumble filter, de-esser, volume levelling
  - Bass, Warmth, Clarity and Air sliders
  - echo spaces: Room, Hall, Cathedral, Dimension
- **Sound library:** 13 effects, 6 music beds (by mood) and 8 ambiences, all made by the app's own sound
  generator (no copyright issues). You can also upload your own background sound.
- Then: title, pick a community, post
- **Drafts survive the app being closed**: if Android closes the app while you're editing (screen
  off, another app), your unfinished post comes back as you left it. The draft stays private on
  the phone (never backed up) and is deleted when you post, press Retake, sign out or delete
  your account, or after 3 days
- The screen stays on while you record, preview and post (a dark screen would cut off the mic)

### 5. Listening
- Full-screen swipe feed (like Reels) with visuals that move with the voice
  (9 visual styles, 8 colour sets). The screen stays on while a post plays
- Posts play one after another, even with the screen off; car and headset buttons work
- Mini player while browsing, and a notification with playback controls
- Playback speed 1×, 1.5× or 2×

### 6. Smart feed (algorithm)
- **For You** learns from what you finish, skip or replay, and from reactions and comments
- It understands how each post *sounds* (energy, deep or bright voice, pace, music,
  effects, echo): a 12-number sound fingerprint
- It also weighs favourite communities and people, how new a post is, and how much others
  like it, plus a bit of discovery
- **Drive mode** (🚗): big buttons, non-stop For You, screen stays on. If For You is empty it
  plays the newest posts from your communities, and starts over when you've heard everything
- Settings: turn personalisation off, reset recommendations
- **Quality test**: two pretend listeners (one likes calm posts, one likes hype posts) each get
  6 rounds of 10 posts. From round 2 on, all 10 posts match their taste. It learns fast, but it
  shows no variety yet: discovery and variety are next on the algorithm plan

### 7. People
- Six sound reactions: 👏 😂 😮 👍 ❤️ 🔥
- Voice comments with replies
- Follow people; profiles show their posts and follower counts

### 8. Voice chat
- One-to-one and group chats (up to 10), with messages arriving live
- Sent and Played marks, unread badge
- Message requests from people who don't follow you: accept, decline or block

### 9. Safety
- Report posts, comments, messages and people
- Block people, mute communities, mark posts "Not interested"
- Moderator reports screen (Remove or Keep)
- Anything reported by 3+ people is hidden until a moderator reviews it

### 10. Legal
- Draft Privacy Policy, Terms of Use and Community Guidelines, readable in the app
- **Download my data** in Settings

---

## ⏳ Waiting

### Needs you
1. **Supabase**
   - [x] Run SQL files 07–11
   - [ ] Run SQL file 12 (`20261208000012_envelope_size.sql`): lets 2-minute posts through
   - [ ] Run SQL file 13 (`20261208000013_for_you_never_runs_dry.sql`): For You keeps playing
     posts you've heard (after the new ones) instead of running out
   - [ ] Run SQL file 14 (`20261208000014_count_listens_after_reactions.sql`): a listen still
     counts when you reacted or commented first, so well-liked posts don't look less popular
   - [ ] Authentication → URL Configuration → Redirect URLs → add `voicespace://login-callback`
     (fixes the "localhost" email link)
2. **Test on your phone** and send screenshots of anything wrong. The list of things to try
   is at the top of [`CHECKLIST.md`](CHECKLIST.md)
3. **Legal texts:** fill in your company name, address and emails, and have a lawyer review them
   (`app/src/main/assets/legal/`)

### Needs an outside service (you need to decide)
4. **Push notifications:** a free Firebase account (I'll give step-by-step instructions)
5. **Speech-to-text:** a small rented server (VPS) running faster-whisper, free software
   instead of a paid service. Unlocks captions, search by words, automatic moderation,
   removing "um/uh", and a smarter For You.
6. **Approving posts:** everything is approved automatically for now. Fine for testing,
   **not** for a public launch; changes once item 5 exists.

### I build next, in the spec's order (§10)
7. **Safety basics:** anonymity checks with tests (raw recording never uploaded, file details
   stripped), and the "I have the rights" tick saved with each uploaded post
8. **Fair reporting:** reports weighted by how trustworthy the reporter is, no reports from
   brand-new accounts, limits on how often people can report, post, comment and message
9. **Under-18 rules:** only mutual follows can message them, hidden from adult search, no 18+
   communities, no Drive mode, quiet notifications at night
10. **Push notifications** (after item 4)
11. **Speech-to-text features** (after item 5)
12. **Studio, part 2:** drag and cut clips on a timeline, pitch and "voice size" sliders, more
    effects (megaphone, walkie-talkie, old record, underwater, 8-bit), speed 0.75×–1.5×
13. **For You v2:** understands what posts are *about*, not just how they sound (after item 11)
14. **Drive mode limits:** playback only, one-time safety notice; Android Auto later
15. **Polish and Play Store:** offline caching, accessibility checks, signed release, store
    listing and screenshots, data safety form

---

## Database updates (migrations)

| File | What it adds |
|---|---|
| `20261207000001_core.sql` | Profiles, communities, follows, blocks, reports |
| `20261207000002_content.sql` | Posts, comments, reactions, listening data |
| `20261207000003_chat.sql` | Voice chat |
| `20261207000004_storage.sql` | Audio and image storage |
| `20261207000005_remove_abandoned_communities.sql` | Cleanup of empty communities |
| `20261207000006_feeds.sql` | Feeds (Following, Communities) |
| `20261207000007_effects.sql` | Effects and visuals on posts |
| `20261207000008_rift_style.sql` | Rift visual style |
| `20261207000009_for_you.sql` | For You algorithm |
| `20261208000010_chat_list.sql` | Chat list with unread counts |
| `20261208000011_moderation.sql` | Reports screen and auto-hide |
| `20261208000012_envelope_size.sql` | Room for the visual data of 2-minute posts |
| `20261208000013_for_you_never_runs_dry.sql` | For You never runs out: heard posts come after new ones |
| `20261208000014_count_listens_after_reactions.sql` | A listen counts even after you reacted or commented |

All of them are also combined in `supabase/all_in_one.sql`.
