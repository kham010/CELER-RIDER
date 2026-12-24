# LOCAL-01 — Implementation Report (`Awideg Rider`)

**Date:** 2026-12-24  
**Scope:** Controlled local hardening without changing approved business behavior, Room schema (`awideg_rider_db` v4), migrations (`1→2`, `2→3`, `3→4`), schemas (`1.json`–`4.json`), Supabase API contracts, dependencies, or signing configs.

> **Git diff note:** This workspace contains no `.git` directory (`fatal: not a git repository`), so `git diff` is unavailable. Every modified and created file is listed exhaustively below.

---

## 1. Changed Production Files

| File | Symbol(s) Modified | Reason | Before → After |
|---|---|---|---|
| `app/src/main/java/com/example/data/sync/ExceptionalOutboxSyncWorker.kt` | `doWork()`, `Companion.TAG`, imports (`Log`, `IOException`, `CancellationException`) | Task A — Prevent swallowed coroutine cancellation and add safe class-name diagnostics without leaking PII. | Caught `Exception` silently and turned `CancellationException` into `Result.retry()`. Now rethrows `CancellationException`, logs only exception simple class name on `IOException` / unexpected `Exception`, and keeps `Result.retry()` so pending DEC-12 outbox rows are never dropped or marked `DELIVERED`. |
| `app/src/main/java/com/example/domain/DeliveryLifecycleEngine.kt` | `applyServerCancellation(...)` | Task B — Restrict server-only cancellation helper to module-internal visibility (0 production callers outside tests). | `fun applyServerCancellation(...)` (public) → `internal fun applyServerCancellation(...)`. Normal `transition()`/`advance()` behavior unchanged. |
| `app/src/main/java/com/example/data/demo/DemoModeController.kt` | `DemoAwareRiderDispatchRepository.advanceDeliveryStage(...)`, `reportCodCashCollected(...)` | Task C — Prevent Demo Mode deliveries (`del_UUID`) from calling production `SupabaseRiderDispatchRepository` RPCs. | Always delegated to `prodRepository`. Now routes to `currentDemoRepository()` when `demoModeFlow.first()` is `true`, and to `prodRepository` when `false`. |
| `app/src/main/java/com/example/data/local/PreferencesManager.kt` | `Keys.DEMO_FIXTURES_SEEDED`, `demoFixturesSeededFlow`, `isDemoFixturesSeeded()`, `setDemoFixturesSeeded()` | Task C — Track Demo Mode notification fixture seeding in DataStore with zero Room migration. | Added optional boolean preference key `demo_fixtures_seeded` (defaults to `false`). |
| `app/src/main/java/com/example/data/repository/AwidegRepository.kt` | `notifications`, `seedInitialDataIfNeeded(...)`, `clearDemoFixturesIfSeeded()` | Task C — Prevent fabricated `#AWD-1042` demo notification from leaking into production notifications after Demo Mode is turned off. | `seedInitialDataIfNeeded(seedFixtures: Boolean = false)` now accepts `markAsDemoSeeded: Boolean = false`. `notifications` flow hides demo fixture IDs when `demoFixturesSeeded && !demoModeEnabled`. `clearDemoFixturesIfSeeded()` deletes only fixture IDs when Demo Mode turns off, leaving real notifications and direct test calls intact. |
| `app/src/main/java/com/example/ui/viewmodel/AwidegViewModel.kt` | `setDemoModeEnabled(enabled: Boolean)` | Task C — Wire demo fixture flag and cleanup to the Demo Mode toggle. | Enabled: passed `seedFixtures = true` only. Now passes `seedFixtures = true, markAsDemoSeeded = true` on enable and calls `repository.clearDemoFixturesIfSeeded()` on disable. |

## 2. Created Test Files

| File | Tests Added (6 total) |
|---|---|
| `app/src/test/java/com/example/Local01HardeningTest.kt` | 1. `TASK-A worker rethrows CancellationException and keeps pending outbox intact`<br>2. `TASK-A worker retries on IOException failure and succeeds once backend confirms without completing delivery`<br>3. `TASK-B applyServerCancellation is internal and local transitions cannot cancel`<br>4. `TASK-C production startup never seeds demo notifications and disabling demo clears demo fixtures only`<br>5. `TASK-C default verification wiring without demo switch rejects demo credentials`<br>6. `TASK-C demo dispatch repository isolates stage advances and COD reports from production override` |

## 3. Created Documentation Files

- `docs/local-01/LOCAL-01-CODE-AUDIT.md`
- `docs/local-01/LOCAL-01-IMPLEMENTATION-REPORT.md`
- `docs/local-01/LOCAL-01-TEST-REPORT.md`
- `docs/local-01/LOCAL-01-GAP-REGISTER.md`

## 4. Explicitly Unchanged (Per Constraints / Stop Conditions)

- `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`, `app/proguard-rules.pro`.
- `RiderDatabase.kt` (v4), `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`, and exported schemas `1.json`–`4.json`.
- `SupabaseConfig.kt`, all Supabase RPC names/DTOs/contracts, and all money representations (`Long` MAD centimes).
- Pickup QR transition (`ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`) — stopped pending DEC-06 owner approval.
- All 255 pre-existing unit/Robolectric tests.

## 5. Commands Executed & Actual Outcomes

| Command | Result |
|---|---|
| `./gradlew :app:tasks --all --console=plain \| head -n 120` | **EXIT 0** — Task graph resolved and listed. |
| `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL** — 53 suites, 261 tests, 0 failures, 0 errors, 0 skipped (1m 29s). |
| `./gradlew :app:assembleDebug :app:compileReleaseKotlin --console=plain` | **BUILD SUCCESSFUL** — Debug APK assembled and Release Kotlin compiled cleanly (1m 5s). |
| Environment prerequisite check (`my-upload-key.jks`, signing env vars, `google-services.json`, `.env`, `.git`) | All absent/unset in this container — signed `:app:assembleRelease` **not executed**. |

## 6. Remaining Blockers & Owner-Approval Risks

1. **DEC-06 (Pickup QR contract):** Tap-only pickup transition remains a security gap until QR format, RPC contract, fallback policy, and backend enforcement are approved.
2. **Stage 8 (Production delivery verification):** `RemoteDeliveryVerificationGateway` and RPCs (`verify_delivery`, `get_verification_attempt`, `report_exceptional_delivery`, `get_delivery_resolution`) are not yet implemented/wired; `ExceptionalOutboxSyncWorker` cannot sync in production until wired.
3. **Demo Mode in release builds:** Toggle and mock classes remain in `app/src/main` because Demo Mode is currently supported in both variants. Owner decision needed to restrict Demo Mode to `debug` / `BuildConfig.DEBUG`.
4. **R8 / Release signing / `google-services.json`:** `isMinifyEnabled = false`, default upload keystore missing, `app/google-services.json` missing.
5. **Local-only production paths:** `reportCodCashCollected`, earnings totals, delivery history, profile display fields, and `cancelOfflinePendingAttempt` remain local Room/DataStore until backend contracts are added.
