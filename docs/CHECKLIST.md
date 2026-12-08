# VoiceSpace: Feature checklist

*Updated: 8 December 2026. Covers every feature in [`SPEC.md`](SPEC.md) v0.2: §2 (features),
§5 (database additions) and §10 (backlog). The short summary is in [`STATUS.md`](STATUS.md).*

## How to read it

Each feature has three marks:

1. **Built**: ✅ yes · 🟡 partly · ⏳ not yet. Checked against the code, not the spec's own marks.
2. **Auto-tested**: ✅ an automatic test covers it (app tests in `app/src/test`, or database tests
   in `supabase/tests/01_rls_test.sql`) · ⏳ no automatic test.
3. **On phone**: ✅ you confirmed it on your phone · ⏳ not yet · — can't be tried on a phone.

## Summary

| Part | Rows | Built | Auto-tested | On phone |
|---|---|---|---|---|
| §2 Features | 153 | ✅ 89 · 🟡 15 · ⏳ 49 | 59 of 153 | 11 of 153 |
| §5 Database additions | 10 | ✅ 0 · 🟡 2 · ⏳ 8 | 0 of 10 | — |
| §10 Backlog | 10 | ✅ 1 · 🟡 2 · ⏳ 7 | 1 of 10 | 0 of 10 |

Automatic tests today: **95 app tests**, **80 database checks** and the **For You quality test**
(3 checks with pretend listeners), all passing.

**Confirmed on your phone so far:** signing in; recording and posting a short post; swiping
through the sound looks and hearing them; playing posts in the feed; uploading a sound file;
opening Drive mode; opening the Music & ambience sheet; opening the Pads sheet.

## Try these on your phone next

Built today, not confirmed on the phone yet:

1. **Long clips and your own music** no longer crash the app (out of memory).
2. **The feed follows the player**: when a post ends, the screen moves on to the next one with it.
3. **Long posts (over about 80 seconds, up to 2 minutes) publish.** Run SQL file 12 first.
4. **Tool sheets** (Music, Pads, Trim, More) open full height and scroll.
5. **Drive mode never goes quiet**: if For You is empty it plays the newest posts from your
   communities, starts over when everything's been heard, and has a "Look again" button.
   For You itself needs SQL file 13.
6. **Music in the Studio**: the "Music & ducking" section, the pink music line on the timeline,
   and your own music playing straight after you load it.
7. **Your pads stay** on the soundboard after you post.
8. **The new posting screen**: one swipe row (Scenes first, then Voices), the **Pro sound**
   switch, **Undo**, and four buttons (Music, Pads, Trim, More).
9. **Switching apps keeps your place**: start a recording, go to another app, come back. You
   should still be on the posting screen with your recording, not back on For You. Picking your
   own music from the phone should bring you back to the open Music sheet.
10. **Scenes keep your changes**: pick a scene, change the music or Pro sound, then swipe to a
    voice. Your changes stay; only what the scene added goes.
11. **Undo** goes back one control at a time (two sliders = two steps).
12. **Pads in the music outro**: tap a pad after your last word; it lands at the end of your voice.
13. **Solo and Anonymous**: with the Anonymous voice, turn Solo on in the Studio and post. The
    post must still sound disguised.
14. **Offline**: open the app with no connection after a long time away. You should see
    "You're offline", not the sign-in screen.
15. **Music intro**: with music on, the trim playhead, the pink music line and the Studio sound
    markers should line up with what you hear.
16. **Your unfinished post comes back**: start a post (record or upload, pick a scene or music),
    then lock the phone or leave the app for a long time, or force-stop it in Settings → Apps →
    VoiceSpace. Open it again: the post should be back with "Your unfinished post is back, just
    as you left it." After posting or pressing Retake, it should not come back.
17. **Pads while recording without headphones**: no sound and no vibration (the mic would catch
    them), but the pad flashes, an "N pads added" count appears, and a line explains you'll hear
    them on playback. With headphones you hear them and feel a small tick. Play it back: the
    pads should be where you tapped.
18. **The look's name and icon** at the top of the swipe row sit in the middle of the screen.
19. **While recording or posting**: the bottom menu is hidden, and Back does nothing while a
    post is uploading.
20. **The screen stays on**: record for a minute, preview your post on the loop, and listen to
    posts in the full-screen feed without touching the phone. The screen shouldn't go dark,
    and the recording shouldn't go silent. Pause playback: the screen can turn off again.

## Where the code and the spec's marks differ

1. Built, though the spec still marks them ⏳: Magic ("Pro sound"), Scenes, soundboard pads,
   Ambience lane, auto-ducking, Punch, playback speed 1×/1.5×/2×, and the plain visual when the
   phone's animations are turned off.
2. The spec says 6 colour sets, 12 sound effects and 10 backgrounds; the app has 8 colour sets,
   13 effects (Airhorn added), 6 music beds and 8 ambiences.
3. The post menu (Not interested, Report…) opens from the ⋮ button, not a long-press.
4. The spec's Anonymous Confession scene locks the disguise. It did this morning; the one-row
   posting screen removed the lock (commit 54fbf60), so it isn't locked now.

---

## §2 Features

### 2.1 Accounts

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Sign up and sign in (email + password, or Google) | ✅ | ⏳ | ✅ | The Google button shows only when a Google client ID is set |
| Sign out | ✅ | ⏳ | ⏳ | |
| Password reset; email links open the app (`voicespace://login-callback`) | ✅ | ⏳ | ⏳ | Needs the redirect URL added in Supabase (see STATUS) |
| Pseudonymous: handle + avatar, real name never shown | ✅ | ✅ | ⏳ | Handle rules: app and database tests |
| Age gate: 13+ only | ✅ | ✅ | ⏳ | App age tests; database "under-13 rejected" |
| Profile: handle, avatar, bio, communities, posts, follower counts | ✅ | ✅ | ⏳ | Database: can't edit someone else's profile |
| In-app account deletion | ✅ | ✅ | ⏳ | Database: ownership passes on, posts removed |
| Download my data | ✅ | ⏳ | ⏳ | One JSON file with 7-day links to your recordings |

### 2.2 Communities

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Search by name and category | ✅ | ✅ | ⏳ | App repository tests |
| Join and leave | ✅ | ✅ | ⏳ | Database: member count, owner can't leave |
| Create (name, description, category, icon) | ✅ | ✅ | ⏳ | App name rules; database "creator becomes owner" |
| Roles owner / moderator / member; ban members, change roles | ✅ | ✅ | ⏳ | Database: plain members can't ban or promote themselves |
| Community feed (New / Top) | ✅ | ✅ | ⏳ | |
| Empty, abandoned communities are removed | ✅ | ✅ | ⏳ | |

### 2.3 Visual identity: "Rift"

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Dark space look with violet / cyan / magenta glow | ✅ | ⏳ | ⏳ | |
| Fonts: Unbounded + Inter | ✅ | ⏳ | ⏳ | |
| App icon, logo, welcome screen with a breathing logo | ✅ | ⏳ | ⏳ | |
| Floating bottom menu with a glowing Record button | ✅ | ⏳ | ⏳ | |
| Community icons drawn in the Rift style | ✅ | ⏳ | ⏳ | A ring colour + topic symbol when there's no picture |
| WCAG AA contrast check for all text | ⏳ | ⏳ | ⏳ | Planned with polish (§2.15) |

### 2.4 Recording & upload

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Record with a live level and timer | ✅ | ✅ | ✅ | App test: level meter |
| Upload a file (MP3, M4A, WAV, OGG, FLAC) | ✅ | ⏳ | ✅ | Decoding uses Android's own decoder |
| Limits: post 2 min, comment 60 s, chat message 60 s | ✅ | ⏳ | ⏳ | Also enforced by the database |
| 2-minute posts can be published | ✅ | ✅ | ⏳ | Fixed today; needs SQL file 12 |
| Trim start and end | ✅ | ✅ | ⏳ | |
| Preview before posting (the clip loops) | ✅ | ⏳ | ✅ | Heard while swiping the looks |
| Output: AAC in .m4a, 48 kHz mono, ~64 kbps | ✅ | ⏳ | ✅ | A short post was published and played |
| Rights confirmation on upload, saved with the post | 🟡 | ⏳ | ⏳ | An "I have the right" dialog appears before picking a file; nothing is saved with the post |
| Uploads get exactly the same processing as recordings | ✅ | ⏳ | ⏳ | Same pipeline; anonymity checks are in 2.5.8 |

### 2.5 Sound shaping (Studio)

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Magic: one "Pro sound" switch (clean-up + even volume + Punch) | ✅ | ✅ | ⏳ | Top of the posting screen, on by default (today) |
| Sound looks: swipe through 12 looks, heard straight away on the loop | ✅ | ✅ | ✅ | Checked on the earlier screen; the new one-row screen isn't checked yet |
| Scenes: one-tap presets | ✅ | ✅ | ⏳ | See 2.5.7 |
| Studio: the mixing table for full control | 🟡 | ✅ | ⏳ | See 2.5.1 |
| Plain-English names; real values (dB, ms) only in an "Advanced" drawer | 🟡 | ⏳ | ⏳ | Plain names are used, but there's no Advanced drawer and the Studio shows dB |
| Side buttons on the posting screen | ✅ | ⏳ | ⏳ | Now four: Music, Pads, Trim, More (visual colours + Studio) |

#### 2.5.1 Mixing table

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Faders for voice, music and effects, with Mute and Solo | ✅ | ✅ | ⏳ | Solo is only for listening; the post gets the full mix, rebuilt for exactly your settings |
| Ambience lane | ✅ | ✅ | ⏳ | |
| Pan per lane | ⏳ | ⏳ | ⏳ | |
| Effect chain per lane | ⏳ | ⏳ | ⏳ | Effects still apply to the voice only |
| Timeline: zoom, drag, split, delete, fades, several takes | 🟡 | ⏳ | ⏳ | View-only timeline: clip shape, playhead, placed sounds (tap to remove), music line |
| Unlimited undo / redo | 🟡 | ⏳ | ⏳ | Undo up to 50 steps (posting screen and Studio), one step per control; no redo |
| Master always on: -16 LUFS loudness + true-peak limiter | 🟡 | ✅ | ⏳ | The -1 dB peak limiter is always on; levelling can be switched off ("Even out the volume") |
| Non-destructive project; live preview; Publish renders the .m4a | 🟡 | ⏳ | ⏳ | Live preview and render work; an unfinished post is kept as a private draft (its choices in a small JSON file, plus the voice), one at a time; no lanes, clips or automation |

#### 2.5.2 Auto-ducking ("radio" behaviour)

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Music drops while you talk and comes back up in pauses | ✅ | ✅ | ⏳ | |
| Worked out from where speech really is, so it stays right after trims | ✅ | ✅ | ⏳ | Uses the cleaned, trimmed voice |
| Controls: on/off (on by default with music), How much, How fast | ✅ | ✅ | ⏳ | Default -12 dB (spec says about -15) |
| Advanced values: -6 to -24 dB; fade down ~150 ms, hold ~300 ms, up ~600–800 ms | ✅ | ✅ | ⏳ | "Normal" is 150 / 250 / 500 ms; Smooth and Snappy differ |
| Intro / outro: music before the first word, rises after the last, fades out | ✅ | ✅ | ⏳ | 1.2 s intro; outro fades over 1.5 s; can be switched off |
| Swell: music comes fully back up in longer pauses | ✅ | ✅ | ⏳ | After 0.7 s on Normal (spec says ~1.5 s), 1.2 s on Smooth |
| Same ducking for the Ambience lane, optionally sound effects | ✅ | ✅ | ⏳ | Ambience dips more gently; the effects option has no test |
| Ducking curve shown on screen | ✅ | ✅ | ⏳ | Pink line in the Music sheet and on the Studio timeline; lines up with the mix when there's a music intro |

#### 2.5.3 Voice polish

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Noise reduction, rumble filter, de-esser, volume levelling | ✅ | ✅ | ⏳ | |
| Tone sliders: Bass, Warmth, Clarity, Air | ✅ | ✅ | ⏳ | |
| Punch (one-knob compressor) | ✅ | ✅ | ⏳ | |
| Breath reduce | ⏳ | ⏳ | ⏳ | |
| Tighten pauses | ⏳ | ⏳ | ⏳ | |
| Remove filler words ("um", "uh") | ⏳ | ⏳ | ⏳ | Needs speech-to-text (2.11) |
| Studio Voice (server-side AI) | ⏳ | ⏳ | ⏳ | |

#### 2.5.4 Voice character & effects

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Spaces: Room, Hall, Cathedral, Dimension | ✅ | ✅ | ⏳ | |
| More spaces (Studio, Cave, Stadium, Bathroom) + "Room size" slider | ⏳ | ⏳ | ⏳ | |
| Character looks: Robot, Giant, Tiny, Radio, On the phone, Canyon, Anonymous | ✅ | ✅ | ✅ | They're part of the 12 looks |
| Pitch and Formant sliders | ⏳ | ⏳ | ⏳ | Pitch shifting exists inside some looks, with no slider |
| Echo / Delay with amount and time | 🟡 | ✅ | ⏳ | A fixed echo (the Canyon look); no amount or time controls |
| More characters: Megaphone, Walkie-talkie, Old record, Underwater, 8-bit | ⏳ | ⏳ | ⏳ | |
| Auto-tune, Harmony, Doubler | ⏳ | ⏳ | ⏳ | |
| Speed 0.75×–1.5× without changing pitch | ⏳ | ⏳ | ⏳ | The time-stretch code exists and is tested, but there's no speed control |
| Reverse a selection, Tape stop | ⏳ | ⏳ | ⏳ | |
| Hear yourself in headphones while recording | ⏳ | ⏳ | ⏳ | Only pads are heard live (with headphones) |

#### 2.5.5 Music & beds

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Backgrounds made by the app's own sound generator | ✅ | ⏳ | ⏳ | 6 music beds + 8 ambiences (spec says 10 backgrounds) |
| Music & ambience sheet: one place to choose both | ✅ | ⏳ | ✅ | Opening checked |
| Upload your own background sound | ✅ | ✅ | ⏳ | Plays straight after loading (fixed today) |
| Rights confirmation on background uploads | 🟡 | ⏳ | ⏳ | Same dialog as 2.4; nothing saved |
| Browse by mood | 🟡 | ⏳ | ⏳ | Each music chip shows its mood; no mood filter, no "Funny" music yet |
| Loops to the voice length, fades in and out | ✅ | ✅ | ⏳ | |
| No commercial songs: library or your own audio only | 🟡 | ⏳ | ⏳ | The library is all original; the dialog warns; nothing checks uploads |
| Audio fingerprinting of uploads | ⏳ | ⏳ | ⏳ | |
| AI-generated music | ⏳ | ⏳ | ⏳ | |

#### 2.5.6 Sound effects & ambience

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Sound effects made by the app's own generator | ✅ | ⏳ | ⏳ | 13 (spec says 12) |
| Soundboard: 12-pad grid | ✅ | ⏳ | ✅ | The Pads sheet opening was checked |
| Tap pads while recording; they land where you hit them | ✅ | ⏳ | ⏳ | Heard live only with headphones. Without them: no sound or vibration (the mic would catch it), but the pad flashes, an "N pads added" count shows and a line says they're heard on playback |
| Tap pads while previewing to drop sounds in | ✅ | ⏳ | ⏳ | A tap during the music intro or outro lands at the nearest end of your voice. Mixing at the right moment is tested; the pad taps aren't |
| Choose which sounds sit on your pads; kept after each post | ✅ | ⏳ | ⏳ | Long-press a pad; kept after posting. A scene's own pads are never saved into your soundboard |
| Ambience: Rain, Café, City, Forest wind, Ocean, Fireplace, Night crickets, Space hum | ✅ | ✅ | ⏳ | Looped and ducked |
| Spatial / 8D movement for headphones | ⏳ | ⏳ | ⏳ | |

#### 2.5.7 Scenes

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| 8 Scenes, each setting voice, tone, music, ducking, ambience, pads and visual | ✅ | ✅ | ⏳ | Radio Host, Late-Night Podcast, Storyteller, Anonymous Confession, Hype, Comedy, Other Dimension, Whisper ASMR |
| Scenes and voices in one swipe row; swiping off a scene gives your sound back | ✅ | ✅ | ⏳ | Today. Your own changes made during a scene (music, clean-up, Pro sound, ducking, volumes) stay |
| Anonymous Confession keeps the disguise locked | ⏳ | ⏳ | ⏳ | Built this morning, removed by the one-row screen |

#### 2.5.8 Anonymity rules

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Raw recording stays on the phone while editing; gone after posting or discarding | ✅ | ✅ | ⏳ | In memory, plus a private draft file so the post survives Android closing the app (never backed up). Deleted when the post is uploaded, on Retake, sign-out or account deletion, and after 3 days; another account's draft is deleted unseen. Old or other people's drafts are also deleted when the app starts. Tests cover the draft's rules, not that posting deletes it |
| Only the finished mix is uploaded; no raw file in storage, cache or logs | ✅ | ⏳ | ⏳ | The upload file is the finished mix, deleted right after |
| Anonymous can't be removed by a later edit | ⏳ | ⏳ | ⏳ | There's no "edit a post" yet, so the rule isn't needed yet |
| Anonymous works on uploaded files exactly as on recordings | ✅ | ⏳ | ⏳ | Same pipeline |
| File details (ID3 tags, device info) stripped from uploads | ✅ | ⏳ | ⏳ | Uploads are decoded to plain sound and re-encoded, so tags aren't copied |
| The app says disguise doesn't guarantee anonymity | ✅ | ✅ | ⏳ | Shown on the Anonymous look and scene, and in the Studio |

#### 2.5.9 Audio engine

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Oboe (C++) low-latency engine | ⏳ | ⏳ | — | Uses Android's standard audio and ExoPlayer |
| Own DSP: EQ, compressor, gate, delay, filters, pitch/time, reverb, noise removal | 🟡 | ✅ | — | All in Kotlin; no gate; own pitch/time and noise removal instead of SoundTouch or RNNoise |
| Decide between Superpowered and our own engine | ⏳ | ⏳ | — | Needed before live monitoring and auto-tune |
| No GPL libraries | ✅ | ⏳ | — | |
| Preview and final post use the same effect chain | ✅ | ⏳ | — | |

### 2.6 Visual effects for playback

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| 9 visual styles and colour sets, chosen with a live preview | ✅ | ✅ | ⏳ | 8 colour sets (spec says 6) |
| Animated on the listener's phone from stored sound levels (no microphone needed) | ✅ | ✅ | ⏳ | Falls back to the waveform if the levels can't load |
| Respect the phone's "remove animations" setting | ✅ | ⏳ | ⏳ | Shows the Minimal style |
| Small visuals in comment and chat bubbles | ⏳ | ⏳ | ⏳ | |

### 2.7 Listening & feeds

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Full-screen vertical swipe feed with visuals | ✅ | ⏳ | ✅ | Playing posts checked |
| Posts play one after another, also with the screen off; the feed follows | ✅ | ⏳ | ⏳ | The feed following the player was fixed today |
| Car and headset buttons, mini player, media notification | ✅ | ⏳ | ⏳ | |
| Tabs: For You, Following, Communities | ✅ | ✅ | ⏳ | Database feed tests |
| Post menu: Not interested, Report | ✅ | ✅ | ⏳ | From the ⋮ button; also Mute community and Block |
| "Show less from this community" | ⏳ | ⏳ | ⏳ | The database already understands it; there's no button |
| Playback speed 1× / 1.5× / 2× | ✅ | ⏳ | ⏳ | In the mini player and the feed |
| Captions under the player | ⏳ | ⏳ | ⏳ | Needs speech-to-text (2.11) |

#### 2.7.1 Drive mode

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Big buttons, screen stays on | ✅ | ⏳ | ✅ | Opening checked |
| Non-stop: never goes quiet | ✅ | ✅ | ⏳ | Today: falls back to your communities' newest, starts over (also when loading more fails), "Look again"; database tests for For You order |
| Playback only (no recording, chat or typing); one big reaction button | ⏳ | ⏳ | ⏳ | |
| One-time "don't use your phone while driving" notice | ⏳ | ⏳ | ⏳ | |
| Android Auto | ⏳ | ⏳ | ⏳ | |

### 2.8 For You

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Learns from finishes, skips, replays, reactions, comments, follows | ✅ | ✅ | ⏳ | |
| Sound fingerprint: 12 numbers per post | ✅ | ✅ | ⏳ | The For You quality test: pretend listeners get only posts that match their taste from round 2 on (no variety yet) |
| Weighs favourite communities and people, freshness, others' finishes, discovery | ✅ | ✅ | ⏳ | |
| Settings: personalisation off, reset recommendations | ✅ | ✅ | ⏳ | Reset is tested; the switch isn't |
| v2: topics from transcripts, interest vector, two-stage ranking, diversity, cold start | ⏳ | ⏳ | ⏳ | Needs speech-to-text (2.11) |
| Only approved posts; never blocked people or muted communities | ✅ | ✅ | ⏳ | Pending and blocked are tested; muted isn't |
| Lower authors whose reports were upheld | ⏳ | ⏳ | ⏳ | |
| Under-18s: nothing from 18+ communities | ⏳ | ⏳ | ⏳ | See 2.14 |

### 2.9 Comments, reactions, follows

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Voice comments with one level of replies | ✅ | ⏳ | ⏳ | |
| Six sound reactions | ✅ | ✅ | ⏳ | Database: counted, one per person |
| Follow people | ✅ | ✅ | ⏳ | Database: Following feed |

### 2.10 Voice chat

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| 1:1 and groups up to 10, live delivery, Sent and Played marks, unread badge | ✅ | ✅ | ⏳ | Database: conversations and unread counts |
| Message requests from non-followers: accept, decline, block | ✅ | ✅ | ⏳ | |
| Push notifications | ⏳ | ⏳ | ⏳ | See 2.12 |

### 2.11 Transcription (speech-to-text)

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| faster-whisper worker on a rented server: transcripts + word timings | ⏳ | ⏳ | ⏳ | Needs your decision on a server |
| Uses: text moderation, captions, search, topics for the feed | ⏳ | ⏳ | ⏳ | |

### 2.12 Notifications

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Firebase push: messages, comments, replies, reactions | ⏳ | ⏳ | ⏳ | Needs a Firebase account |

### 2.13 Safety & moderation

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Report posts, comments, messages, people; block; mute community; Not interested | ✅ | ✅ | ⏳ | Muting has no test |
| Moderator reports screen (Remove / Keep) | ✅ | ✅ | ⏳ | |
| Hidden for review after 3 reports | ✅ | ✅ | ⏳ | |
| Reports weighted by the reporter's trust | ⏳ | ⏳ | ⏳ | |
| Ignore reports from brand-new accounts and from people the author blocked | ⏳ | ⏳ | ⏳ | |
| Limit how many reports a person can file per hour | ⏳ | ⏳ | ⏳ | |
| People whose reports keep being rejected lose weight | ⏳ | ⏳ | ⏳ | |
| Copyright report reason and takedown process | ⏳ | ⏳ | ⏳ | No "copyright" reason in the list yet |
| Automatic moderation from transcripts | ⏳ | ⏳ | ⏳ | Everything is approved automatically for now (testing only) |
| Limits on posting, commenting and messaging (spam) | ⏳ | ⏳ | ⏳ | |
| Moderator action log | ⏳ | ⏳ | ⏳ | |

### 2.14 Under-18 safety rules

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Only mutual follows can start a chat with them | ⏳ | ⏳ | ⏳ | |
| Not findable in search by adults they don't follow | ⏳ | ⏳ | ⏳ | |
| Can't join or be shown 18+ communities | ⏳ | ⏳ | ⏳ | |
| No Drive mode | ⏳ | ⏳ | ⏳ | |
| Notifications off at night by default (22:00–07:00) | ⏳ | ⏳ | ⏳ | |
| Store only the age band (13–17 / 18+), not the birth date | ⏳ | ⏳ | ⏳ | Today only an "age checked" yes/no is stored, no birth date and no band |

### 2.15 Polish

| Feature | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| Offline copies of recently played posts | ⏳ | ⏳ | ⏳ | |
| Error and empty states | 🟡 | ⏳ | ⏳ | Many screens have them; no full pass yet |
| Accessibility: TalkBack labels, contrast, font scaling | 🟡 | ⏳ | ⏳ | Some labels; not checked |
| Performance after phone tests | 🟡 | ⏳ | ⏳ | Memory fixes for long clips done today; spare memory is freed when you leave the app |

---

## §5 Database additions

| Addition | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|
| `posts.rights_confirmed` (upload rights tick) | ⏳ | ⏳ | — | |
| `posts.transcript` + word timings | 🟡 | ⏳ | — | The transcript column exists and stays empty; no word timings |
| `posts.embedding` (feed v2) | 🟡 | ⏳ | — | The column exists (384 numbers); nothing fills it |
| `profiles.age_band` | ⏳ | ⏳ | — | |
| `communities.is_adult` | ⏳ | ⏳ | — | |
| `reports.weight` | ⏳ | ⏳ | — | |
| `profiles.report_trust` | ⏳ | ⏳ | — | |
| `moderation_log` table | ⏳ | ⏳ | — | |
| `transcription_jobs` table | ⏳ | ⏳ | — | |
| `push_tokens` table | ⏳ | ⏳ | — | |

## §10 Backlog

| # | Item | Built | Auto-tested | On phone | Notes |
|---|---|---|---|---|---|
| 1 | Auto-ducking + Magic + Scenes + soundboard pads + Ambience lane | ✅ | ✅ | ⏳ | Music and Pads sheets open; the rest isn't checked |
| 2 | Anonymity checks and the upload rights tick | 🟡 | ⏳ | ⏳ | Most rules already hold in the code; the tests and the saved tick are missing |
| 3 | Fair reporting and rate limits | ⏳ | ⏳ | ⏳ | Only the 3-report auto-hide exists |
| 4 | Under-18 rules | ⏳ | ⏳ | ⏳ | |
| 5 | Firebase push | ⏳ | ⏳ | ⏳ | |
| 6 | Speech-to-text worker → moderation, captions, search | ⏳ | ⏳ | ⏳ | |
| 7 | Studio timeline + undo, then pitch/formant, more effects, speed | 🟡 | ⏳ | ⏳ | Undo is built; the timeline is view-only |
| 8 | For You v2 with topics | ⏳ | ⏳ | ⏳ | |
| 9 | Drive mode limits; Android Auto later | ⏳ | ⏳ | ⏳ | |
| 10 | Polish and Play Store release | ⏳ | ⏳ | ⏳ | A few bits done (memory fixes, some empty and error screens) |

## Extra work not in the spec (built today, not checked on the phone)

| Feature | Built | Auto-tested | On phone |
|---|---|---|---|
| No crash from running out of memory with long clips and your own music | ✅ | ⏳ | ⏳ |
| Tool sheets open full height and scroll | ✅ | ⏳ | ⏳ |
| One icon family everywhere (glowing rounded icons, no emoji) | ✅ | ⏳ | ⏳ |
| "Mixing…" sign while the sound is reworked | ✅ | ⏳ | ⏳ |
| Coming back from another app (or the hourly login renewal) no longer restarts the app and loses an unfinished recording | ✅ | ⏳ | ⏳ |
| Reopening offline with an expired login shows "You're offline" instead of the sign-in screen | ✅ | ⏳ | ⏳ |
| Your unfinished post survives Android closing the app (private draft on the phone) | ✅ | ✅ | ⏳ |
| The bottom menu is hidden while recording, so a recording can't be left running in another tab | ✅ | ⏳ | ⏳ |
| Back does nothing while a post is uploading (leaving would cancel it halfway) | ✅ | ⏳ | ⏳ |
| The screen stays on while recording, previewing, uploading and playing in the full-screen feed (and in Drive mode) | ✅ | ⏳ | ⏳ |
| The look's name and icon are truly centred at the top of the swipe row | ✅ | ⏳ | ⏳ |
| Posting with Solo on keeps your chosen voice (it could post the voice without the Anonymous disguise) | ✅ | ⏳ | ⏳ |
| One fewer full-length copy when mixing, none for the ducking display; one more out-of-memory case caught; a mix you've swiped past stops early | ✅ | ✅ | ⏳ |
| Trim playhead and Studio sound markers line up when the music has an intro | ✅ | ⏳ | ⏳ |
| The posting screen frees spare memory when you leave the app; an open tool sheet survives the file picker | ✅ | ⏳ | ⏳ |
| A listen counts as a view even after you reacted or commented (SQL file 14) | ✅ | ✅ | — |
