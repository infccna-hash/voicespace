# VoiceSpace

A voice-first social app for Android: people share ideas by voice in topic communities, shape
their sound before posting (clean-up, voice looks, music that ducks under speech, sound effects),
reply by voice and chat with voice messages. Kotlin + Jetpack Compose, with a Supabase backend.

## Documents

| File | What it's for |
|---|---|
| [`docs/SPEC.md`](docs/SPEC.md) | The owner's product spec: what should be built (§10 is the backlog, in order) |
| [`docs/STATUS.md`](docs/STATUS.md) | Short summary: what's built, what's waiting, database migrations |
| [`docs/CHECKLIST.md`](docs/CHECKLIST.md) | Every spec feature with three marks: built, auto-tested, checked on a phone |
| [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | What changed when, newest first |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | How the app is put together: packages, audio pipeline, playback, data, tests |
| [`CLAUDE.md`](CLAUDE.md) | How work is done on this repo (team of agents, commands, rules) |
| [`LICENSES.md`](LICENSES.md) | Licences of bundled sounds and fonts |

## Repository layout

```
app/                         Android app (Kotlin, Jetpack Compose, Hilt, MVVM)
  src/main/java/app/voicespace/
    core/                    Config, Supabase client, error messages
    domain/                  Pure validation rules (mirror the SQL checks) and formatters
    data/                    Repositories, models, session state
    audio/                   Recording, decoding, AAC encoding, preview, sound library
      dsp/                   Sound processing: clean-up, effects, tone, echo, ducking, loudness
    player/                  Background playback service and the app-wide player
    ui/                      Screens by feature (onboarding, home, feed, record, drive,
                             communities, profile, settings, social, chat, legal, visual…)
  src/main/assets/sounds/    27 bundled sounds (made by tools/generate_sounds.py)
  src/main/assets/legal/     Draft privacy policy, terms and community guidelines
  src/test/                  App unit tests (95)
supabase/
  migrations/                SQL schema, security rules, functions, storage buckets (14 files)
  all_in_one.sql             All migrations + seed in one file, for the Supabase SQL editor
  functions/delete-account/  Edge Function for in-app account deletion
  seed.sql                   Starter communities
  tests/                     Database rule tests and the For You quality test (local Postgres)
tools/generate_sounds.py     Makes every bundled sound from scratch (numpy + ffmpeg)
```

## Setup

### 1. Supabase

1. Create a project at supabase.com (or run locally with the Supabase CLI).
2. Apply the migrations and seed. Either paste `supabase/all_in_one.sql` into the SQL editor, or:
   ```bash
   supabase link --project-ref <your-ref>
   supabase db push
   psql "$DATABASE_URL" -f supabase/seed.sql
   ```
3. Deploy the account-deletion function:
   ```bash
   supabase functions deploy delete-account
   ```
4. **Auth → URL configuration**: add `voicespace://login-callback` to the redirect URLs (email confirmation and password reset links open the app).
5. **Auth → Providers → Google**: enable it and paste your Google *Web* OAuth client ID and secret.

### 2. Google sign-in (optional)

In Google Cloud Console create two OAuth clients:
- **Web application**: its client ID goes in `local.properties` and in Supabase.
- **Android**: package `app.voicespace` plus your debug keystore SHA-1 (`./gradlew signingReport`). Its ID isn't used in code, but Google requires it to exist.

If `GOOGLE_WEB_CLIENT_ID` is empty, the Google button is hidden.

### 3. Android app

Requires JDK 17 or 21 and the Android SDK (platform 36).

```bash
cp .env.example /tmp/keys   # reference only
# put the values into local.properties (git-ignored), next to sdk.dir:
#   SUPABASE_URL=...
#   SUPABASE_ANON_KEY=...
#   GOOGLE_WEB_CLIENT_ID=...
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Without Supabase keys the app still builds and launches, and shows a "Backend not configured" screen.

## Build and test

Build the app and run the app tests:

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
timeout 550 ./gradlew assembleDebug testDebugUnitTest --console=plain
```

Database tests need Docker. First time, start a Postgres container and load everything:

```bash
docker run -d --name vs-pg -e POSTGRES_PASSWORD=postgres supabase/postgres:17.6.1.136
# wait for it to be ready, then:
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres < supabase/tests/00_storage_stub.sql
for f in supabase/migrations/*.sql supabase/seed.sql; do
  docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < "$f"
done
```

Then, each time:

```bash
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/01_rls_test.sql
```

The script runs inside a transaction and rolls back. It prints `PASS <name>` for each of its 80
checks and finishes with `ALL RLS TESTS PASSED`.

After any change to the For You algorithm, also run the quality test (pretend listeners; it must
stay above its bars and finishes with `ALL FOR YOU QUALITY TESTS PASSED`):

```bash
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/02_for_you_quality.sql
```

When a new migration is added, apply it to the container with the same command, then rebuild
`all_in_one.sql` (command in `CLAUDE.md`).

## Design decisions

- **Sound is processed on the phone.** The raw recording never leaves the phone; just the finished
  mix is encoded (AAC, 48 kHz mono, 64 kbps) and uploaded. While you edit, a private draft is kept
  on the phone (never backed up) so Android closing the app doesn't lose your post; it's deleted
  when you post, press Retake, sign out, or after 3 days. See `docs/ARCHITECTURE.md`.
- **Age gate**: neutral wording, no hint of the cut-off. The birth date is checked on the device and again by the `confirm_age()` RPC; only `birth_year_verified = true` is stored. A failed check is remembered on the device as a boolean so the person can't retry with another date. If someone signs in with Google first and then fails the gate, their just-created account is deleted.
- **Profiles are created by a trigger** on `auth.users`. Clients can only update `handle`, `avatar_url`, `bio` and `onboarding_completed` (column-level grants); the age flag can only be set through the RPC.
- **Privileged actions go through `SECURITY DEFINER` functions** that check `auth.uid()` themselves: banning, role changes, moderating content, starting conversations, marking messages played.
- **Everything a user uploads lives under `<uid>/`** in storage. Upload policies enforce it, and account deletion relies on it.
- **Embedding size is 384** (`gte-small`, which Supabase Edge Functions can run natively). The `posts.embedding` column exists but nothing fills it yet; change `vector(384)` before For You v2 if you choose another model.
- **Owned communities survive account deletion**: ownership passes to the longest-serving moderator, or else the longest-standing member. A community with nobody left to inherit it is removed.
- Avatars and community icons are in **public** buckets. Audio buckets are **private**, and reading audio requires the same visibility as the post, comment or message it belongs to.
- **Temporary:** new posts and comments are approved automatically until moderation from transcripts exists. Fine for private testing, not for a public launch.
