# VoiceSpace: how we work

Voice-first social app (Android, Kotlin + Jetpack Compose; Supabase backend).
- **What to build:** `docs/SPEC.md` (the owner's spec; work from its §10 backlog in order).
- **What's built and what's waiting:** `docs/CHECKLIST.md` (detailed) and `docs/STATUS.md` (summary).
- **How it's put together:** `docs/ARCHITECTURE.md`. **What changed when:** `docs/CHANGELOG.md`.

## The team (agents in `.claude/agents/`)
| Agent | Job | Edits code? |
|---|---|---|
| main session | plans and builds features, fixes what the others find | yes |
| `tester` | build, app tests, database tests, phone install + logcat | no |
| `reviewer` | checks a change for bugs, memory, safety rules, secrets | no |
| `docs-writer` | keeps CHECKLIST, STATUS, CHANGELOG, ARCHITECTURE, README true | docs only |
| `git-keeper` | secrets check, migration bundle, commit, push, APK to `~/VoiceSpace.apk` | no (git only) |

## Every piece of work
1. **Build** the feature (main). Safety features (spec §2.5.8, §2.13, §2.14) need tests, not just UI.
2. **Test**: `tester`. Fix failures, re-test.
3. **Review**: `reviewer` on the commit range or working tree. Fix confirmed findings, re-test.
4. **Document**: `docs-writer` updates the checklist, status and changelog.
5. **Ship**: `git-keeper` commits, pushes, copies the APK.
6. Tell the owner in plain words what changed and what to try on their phone.

Small fixes can run tester → git-keeper and leave review for the end of the session, but nothing
ends a session unreviewed.

## Commands
- Build + tests: `export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64; timeout 550 ./gradlew assembleDebug testDebugUnitTest --console=plain`
- Database tests: `docker exec -i vs-pg psql -U supabase_admin -h localhost -d postgres -v ON_ERROR_STOP=1 < supabase/tests/01_rls_test.sql`
- For You quality (simulated listeners; must stay above its bars after any algorithm change): same command with `supabase/tests/02_for_you_quality.sql`
- Apply a migration locally: same command with the migration file (they're wrapped in begin/commit).
- Rebuild the SQL bundle: `for f in supabase/migrations/*.sql supabase/seed.sql; do echo "-- ===== $f"; cat "$f"; echo; done > supabase/all_in_one.sql`
- adb is at `~/Android/Sdk/platform-tools/adb` (not on PATH). The emulator is unreliable; the owner tests on their phone.

## Rules
- Secrets never go in git: `local.properties`, `.env`, `google-services.json`, keystores. Never ask for the Supabase service-role/secret key; a token, if ever needed, goes in `~/.supabase-token` (chmod 600) written by the owner.
- New migration → `supabase/migrations/` + `all_in_one.sql` + tests in `supabase/tests/01_rls_test.sql`; the owner runs it in the Supabase SQL editor (say which file).
- Functions in SQL: `security invoker` unless there's a reason, always `set search_path = ''`, qualify with `public.`.
- Audio is 48 kHz mono float; a 2-minute clip is 23 MB per copy. Don't add full-length copies in render/publish paths.
- Compose: the main Scaffold pads system bars; don't add status/navigation bar padding in screens (bottom sheets and dialogs handle their own). Never `snapshotFlow { stateFlow.value }`; collect the flow.
- UI text: plain, friendly English. Explanations to the owner: simple, short, numbered.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; push to `origin main`.
- Update `docs/STATUS.md` and `docs/CHECKLIST.md` at the end of every session.
