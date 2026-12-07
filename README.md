# VoiceSpace

A voice-first social app for Android: people share ideas by voice in topic communities.
The product spec lives in [`docs/SPEC.md`](docs/SPEC.md); this repo is built phase by phase from §7 of the spec.

## Status

| Phase | Scope | State |
|---|---|---|
| 1. Foundation | Project setup, auth (email + Google), profiles, 13+ age gate, communities (browse / join / create / moderate), full Supabase schema + RLS, account deletion | **Built** |
| 2. Record & post | Recorder, trim, upload, Following / Communities feeds, player | Not started |
| 3–8 | See spec | Not started |

## Repository layout

```
app/                         Android app (Kotlin, Jetpack Compose, Hilt, MVVM)
  src/main/java/app/voicespace/
    core/                    Config, Supabase client, error mapping
    data/                    Repositories, models, session state machine
    domain/                  Pure validation rules (mirrors the SQL constraints)
    ui/                      Screens by feature: onboarding, home, communities, profile, settings
  src/test/                  Unit tests (validation + repositories against a mocked HTTP engine)
supabase/
  migrations/                SQL schema, RLS policies, RPCs, storage buckets
  functions/delete-account/  Edge Function for in-app account deletion
  seed.sql                   Starter communities
  tests/                     RLS behaviour tests (run against a local Postgres)
```

## Setup

### 1. Supabase

1. Create a project at supabase.com (or run locally with the Supabase CLI).
2. Apply the migrations and seed:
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

## Tests

```bash
./gradlew testDebugUnitTest          # Kotlin unit tests
```

RLS tests need Docker:

```bash
docker run -d --name vs-pg -e POSTGRES_PASSWORD=postgres supabase/postgres:17.6.1.136
# wait for it to be ready, then:
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres < supabase/tests/00_storage_stub.sql
for f in supabase/migrations/*.sql supabase/seed.sql; do
  docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < "$f"
done
docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/01_rls_test.sql
```

The script runs inside a transaction and rolls back. It finishes with `ALL RLS TESTS PASSED`.

## Design decisions in phase 1

- **Age gate**: neutral wording, no hint of the cut-off. The birth date is checked on the device and again by the `confirm_age()` RPC; only `birth_year_verified = true` is stored. A failed check is remembered on the device as a boolean so the person can't retry with another date. If someone signs in with Google first and then fails the gate, their just-created account is deleted.
- **Profiles are created by a trigger** on `auth.users`. Clients can only update `handle`, `avatar_url`, `bio` and `onboarding_completed` (column-level grants); the age flag can only be set through the RPC.
- **Privileged actions go through `SECURITY DEFINER` functions** that check `auth.uid()` themselves: banning, role changes, moderating content, starting conversations, marking messages played.
- **Everything a user uploads lives under `<uid>/`** in storage. Upload policies enforce it, and account deletion relies on it.
- **Embedding size is 384** (`gte-small`, which Supabase Edge Functions can run natively). Change `vector(384)` in the migration before phase 5 if you choose another model.
- **Owned communities survive account deletion**: ownership passes to the longest-serving moderator, or else the longest-standing member.
- Avatars and community icons are in **public** buckets. Audio buckets are **private**, and reading audio requires the same visibility as the post, comment or message it belongs to.
