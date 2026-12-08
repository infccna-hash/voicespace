# VoiceSpace: What changed when

Newest first. Built from the git history (times are commit times, Central European Time).
Short commit ids are in brackets, for finding the details with `git show`. Items without an id
aren't committed yet.

---

## 8 December 2026, afternoon (after 14:02)

Fixes for three things the owner ran into on the phone, plus small fixes. Items 1–5 and 7 are
in [b568a5e] (docs in [427f7e5]); item 6 isn't committed yet.

### Posting
1. **Your unfinished post survives the app being closed.** The owner uploaded a file, turned the
   screen off, came back and was asked to upload again: Android had closed the app in the
   background. Now a private draft is kept on the phone: the voice, your own background song
   and every choice (trim, scene, voice, music, ambience, ducking, placed sounds, title,
   community, visual). When you come back it says "Your unfinished post is back, just as you
   left it."
2. The draft is private to the app and never backed up. It is deleted as soon as the post is
   uploaded, when you press Retake, when you sign out or delete your account, and after 3 days.
   It belongs to the account that made it: another account's draft is deleted, never shown.
   Old or other people's drafts are deleted as soon as the app starts, without waiting for you
   to open Record. All draft saving and deleting runs in one queue, and a recording that
   finishes after you've signed out saves nothing.
3. **Pads while recording**: they stay silent without headphones, so the microphone doesn't pick
   them up (and without a vibration, since the mic could hear the buzz; with headphones you feel
   a small tick). The pad flashes, an "N pads added" count appears, and a clearer line with a
   headphones icon says they're silent while you record, added where you tap, and
   heard when you play it back. With headphones you still hear them live.
4. The look's icon and name at the top of the swipe row are now truly centred.
5. The bottom menu is hidden while recording too, so a recording can't be left running in
   another tab. Back does nothing while a post is uploading, since leaving would cancel it
   halfway.
6. **The screen stays on** while you record (a dark screen makes Android cut off the mic, so the
   rest of the recording would be silent), preview on the loop, upload, and while a post plays
   or loads in the full-screen feed, like a video app. Drive mode already did this and now uses
   the same shared piece. When nothing plays, the screen can turn off as usual.
7. New tests: 7 for the draft (it comes back exactly, another account's draft is deleted,
   clearing removes everything, an old draft is deleted, a draft dated in the future is
   deleted, app start drops only old or other people's drafts, no saved choices means no
   draft).

---

## 8 December 2026, late morning to early afternoon (09:39 to 14:02)

The posting screen was rebuilt TikTok-style, the "radio" sound features arrived, the first
phone test led to a round of fixes, and a code review led to another.

### Posting, TikTok-style
1. New full-screen posting: a big record button and Upload; the portal on screen reacts to
   your microphone. [ba874a2]
2. After recording, the clip loops full screen. Swipe left or right through the 12 sound looks,
   each with its own visual; the new sound fades in at the same spot. The looks either side are
   prepared in the background and finished mixes are kept, so swiping back is instant. [ba874a2]
3. Then: title, pick a community, post. The bottom bar and mini player step aside while you
   edit. [ba874a2]
4. **Simpler screen**: Scenes and voices in one swipe row (Scenes first). Swiping off a scene
   gives back the music and polish you had before it. [54fbf60]
5. Side buttons cut from 7 to 4: **Music**, **Pads**, **Trim**, **More** (visual colours and the
   Studio). [54fbf60]
6. **Pro sound** switch at the top (clean-up, even volume and Punch), on by default. [54fbf60]
7. **Undo** on the posting screen and in the Studio. A slider or trim drag counts as one step.
   [54fbf60]
8. A "Mixing…" sign while the sound is being reworked. Music is chosen in one place; Studio
   sections open one at a time with a one-line summary. [54fbf60]
9. The Anonymous Confession scene no longer locks the swipe row (side effect of the one-row
   screen). [54fbf60]

### Radio-style sound
1. **Auto-ducking**: music dips while you talk and comes back up in the pauses. It is worked out
   from where your speech really is, starts dipping just before the first word, stays down
   between words and swells back up in longer pauses. Controls: on/off, How much, How fast
   (Smooth / Normal / Snappy). The curve is drawn under your voice. Ambience dips more gently.
   [225ebbf]
2. **Punch**, a one-knob compressor, and **Magic** (now called Pro sound): clean-up + even
   volume + Punch in one tap. [225ebbf]
3. **8 Scenes** on top of the 12 looks: voice, music, ducking, ambience, pads and visual in one
   tap. [225ebbf]
4. **Soundboard**: 12 pads, live while recording (they land where you hit them) and while
   previewing. [225ebbf]
5. **Ambience lane** with new sounds: Café, City, Fireplace, Space hum. New effect: Airhorn.
   [225ebbf]
6. Sounds you place keep their spot when you trim. [225ebbf]
7. Music is louder by default (it was mostly inaudible once ducked); ducking -12 dB; music comes
   back up after 0.7 s of pause on Normal. [afd1f45]
8. **Intro and outro**: 1.2 s of music before your first word; after your last word the music
   rises, then fades out over 1.5 s. Placed sounds move with it. [afd1f45]
9. Studio: ambience choice, ducking controls and the music-level line on the timeline. Music
   plays again right after you upload your own (the preview used to stop). [afd1f45]
10. New tests: 9 for ducking, Punch and the mix [225ebbf], intro/outro [afd1f45] and the
    swipe row [54fbf60]; later, 2 more (the ducking line matches the mix, and levelling into
    the mix matches the normal levelling) [dc86cbb] and a database check for view counts
    [ca988bb].
11. **For You quality test** (`supabase/tests/02_for_you_quality.sql`) [ca988bb]: two pretend listeners,
    one who likes calm posts and one who likes hype posts, each get 6 rounds of 10 posts and
    finish only what they like. Share of posts matching their taste per round: calm 50%, then
    100% in rounds 2–6; hype 0%, then 100% in rounds 2–6. The bar is at least 80% in rounds 4–6.
    It learns fast, but it shows no variety yet; discovery and variety are next on the
    algorithm plan.

### Fixes after the first phone test
1. **Out-of-memory crash** with long clips and uploaded music fixed: loudness, limiter, noise
   reduction and the visual no longer copy the whole clip; smaller caches for long clips; memory
   freed before decoding a song; backgrounds capped at 2 minutes. If memory still runs out, the
   app frees its caches, tries once more, then explains instead of crashing. [a185163]
2. **2-minute posts** were rejected by the database's size check on the visual data
   (migration 12); clips over 60 s now also store the visual at 15 frames a second. [a185163,
   01e9647]
3. Post visuals fall back to the waveform if the visual data can't be loaded. [a185163]
4. **The feed follows the player**: the sound moved to the next post but the screen stayed;
   the end-of-queue refill never fired either. Publishing frees caches first; clearer messages
   for database rule errors and out-of-memory. [01e9647]
5. **Tool sheets** open full height and scroll (they jittered when taller than the screen).
   [0554051]
6. **Drive mode never goes quiet**: For You now puts posts you've heard after the new ones
   instead of leaving them out (migration 13; only "Not interested" removes a post). Drive mode
   falls back to the newest posts in your communities, starts over when everything's been
   heard, and has a "Look again" button. Skip on the last post refills the queue. [9524f33]
7. **Pads survive publishing** (posting used to reset the soundboard). [84b36cd]
8. **Coming back to the app keeps your place**: returning from another app, or the hourly login
   renewal, used to rebuild the whole app, drop you on For You and lose an unfinished recording.
   Token renewals are now ignored; only who is signed in counts. The posting screen also frees
   spare memory when you leave the app, and an open tool sheet survives the file picker.
   [dc86cbb]

### Fixes from the code review
All in [dc86cbb], except view counts [ca988bb].

1. **Safety**: posting with Solo on could upload the voice without the Anonymous disguise. The
   voice is now rebuilt for exactly the settings being posted.
2. **Login**: reopening the app offline with an expired login no longer shows the sign-in
   screen. If there was no session yet, it says "You're offline".
3. **Memory**: one fewer full-length copy when mixing (the voice is levelled straight into the
   mix), and no copy for the ducking display. One more out-of-memory case is caught, and a mix
   you've already swiped past stops before mixing.
4. **Pads**: a pad tapped during the music outro now lands at the end of your voice instead of
   being lost.
5. **Scenes**: swiping off a scene keeps your own changes (music, noise reduction, Pro sound,
   ducking choices, volumes) and removes only what the scene added. Swapping a pad during a
   scene no longer saves the scene's pads into your soundboard.
6. **Undo**: each control is its own step; only one drag is merged into a step. Undo no longer
   brings back an old pad layout.
7. **Drive mode** starts over if loading more fails at the end of the list.
8. **Display**: the trim playhead, the pink ducking line and the Studio's sound markers are now
   right when the music has an intro.
9. **View counts** (migration 14): a reaction or comment logged within the hour stopped your next
   listen counting as a view or a finish, so well-liked posts looked less popular to For You.
   Now only earlier plays count. (For You already learned from reactions and comments.)

### Look
1. **One icon family**: glowing rounded icons everywhere, no emoji; round side buttons; the
   selected bottom-menu icon glows. [40ce4be]

### Documents
1. Project status page (`docs/STATUS.md`) [0ef2e65], updated with the waiting list in the spec's
   order [de66c92].
2. Spec v0.2 from the owner [18b0898].
3. New: `docs/CHECKLIST.md`, `docs/CHANGELOG.md`, `docs/ARCHITECTURE.md`, `CLAUDE.md` and the
   team's agent notes in `.claude/agents/` [deb1422].

---

## 8 December 2026, early morning (07:40)

### Safety and legal
1. **Moderator reports screen** (shield icon in a community): reported posts and comments
   grouped with their reasons; listen, then Remove or Keep. [c8964e4]
2. Anything reported by 3 or more people is hidden until a moderator decides. [c8964e4]
3. Draft **Privacy Policy, Terms of Use and Community Guidelines**, readable in Settings and
   from the sign-up screen (placeholders to fill in; needs a lawyer's review). [c8964e4]
4. **Download my data** in Settings: one file with 7-day links to your recordings. [c8964e4]
5. Migration 11 with database tests. [c8964e4]

---

## 7 to 8 December 2026, evening and night (19:32 on the 7th to 01:07 on the 8th)

The first working session: from an empty project to a full app.

### Accounts and communities
1. Welcome screen, 13+ age check, email sign-up and sign-in, handle and bio. [81290a8]
2. Community picker, Discover (search and category filter), community pages with join and
   leave, create a community, members list. [81290a8]
3. Profile, settings, sign out, delete your account from inside the app. [81290a8]
4. Database: tables, security rules and tests, starter communities (migrations 01–04). [81290a8]
5. A community is removed when its owner deletes their account and nobody can inherit it
   (migration 05). Plainer sign-in errors; the handle screen's button stays above the
   keyboard. [febb275]
6. If your account was deleted elsewhere, the app signs you out instead of getting stuck; Sign
   out on the loading-error screen. [d81915a]

### Recording and posting
1. Recorder: 2-minute limit, live level, kept in memory only; trim, preview, saved as AAC
   (.m4a). Publish uploads the clip with its waveform and visual data. [34f5e2b]
2. Trim handle kept away from the back gesture (it threw recordings away); asks before
   discarding a recording. [1fcffad]
3. **Upload a sound** as a post (MP3, M4A, WAV, OGG, FLAC), then trim and shape it like a
   recording. Upload your own background sound too (matched in loudness, looped smoothly). Both
   ask you to confirm you have the right to the sound. [ee02710]
4. TEMPORARY: new posts and comments are approved automatically (until moderation exists).
   [34f5e2b]

### Sound
1. Voice clean-up on the phone: rumble filter, noise reduction, even loudness, peak limiter.
   Effects: Deep, High, Robot, Echo, Radio, Telephone and Anonymous (with a clear "not a
   guarantee" notice). [6ebd78c]
2. 10 original sounds made by the app's own generator (7 effects, 3 backgrounds). Sounds placed
   where you are in the clip; background with volume. [6ebd78c]
3. **Sound studio**: mixing table (voice, background, effects) with Mute and Solo; noise
   reduction Off/Light/Medium/Strong, rumble filter, de-esser, even loudness; Bass, Warmth,
   Clarity and Air; spaces Room, Hall, Cathedral and Dimension. A change only redoes the
   steps after it. [f12514f]
4. 12 more original sounds: Portal, Laser, Sparkle, Riser, Impact; Deep space, Nebula, Ocean,
   Night forest, Wind, Synthwave, Heartbeat. [ee02710]

### Listening and feeds
1. Feeds: Communities and Following on Home, community New / Top. Background player with a
   media notification; mini player with seek and 1× / 1.5× / 2×. [34f5e2b]
2. Visuals that move with the voice: 8 styles and 8 colour sets, a plain style when the
   phone's animations are off; full-screen Now Playing (migration 07). [6ebd78c]
3. **Full-screen swipe feed**: one post per screen, plays by itself, tap to pause, moves on at
   the end. [1f9c233]
4. **For You**: a 12-number sound fingerprint per post; learns from finishes, skips and
   replays; weighs communities, people, freshness and others' finishes, plus some discovery.
   For You became the first Home tab (migration 09). [4dedda4]
5. The player takes whole queues: keeps playing with the screen off, car and headset buttons
   work. **Drive mode** with huge Play and Skip buttons, screen kept on. Settings:
   personalisation switch, Reset my recommendations. [4dedda4]

### Design
1. **Rift redesign**: always-dark space colours, Unbounded and Inter fonts, new logo and app
   icon, drawn community icons, floating bottom bar with a glowing Record button, new "rift"
   visual style as the default (migration 08). [8ffd37a]

### People and chat
1. Six sound reactions, voice comments with one level of replies, follows; profile actions
   Follow, Report, Block; post menu Not interested, Mute community, Report, Block; Privacy &
   safety in Settings. [35b632d]
2. **Voice chat**: chat list with unread counts and requests on top, live updates, unread badge;
   voice messages up to 60 s with Sent and Played marks; accept, decline or block requests;
   1:1 or groups up to 10; Message button on profiles (migration 10). [9950ac2]
