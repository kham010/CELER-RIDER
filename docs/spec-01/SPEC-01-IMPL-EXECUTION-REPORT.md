# SPEC-01-IMPL — Execution Report (Repository Inspection, Phase Gate Status & OD-10 Hardening)

> **Date:** `2026-12-24`  
> **Overall Status:** `PARTIAL / BLOCKED AT PHASE A GATE`

---

## 1. Phase Status Summary

| Phase | Status | Reason |
|---|---|---|
| **Phase A — Supabase Backend** | **`BLOCKED`** | Supabase backend source repository, `supabase/` directory, `.sql` migrations, `config.toml`, Supabase CLI/`psql`/`docker`, and staging credentials/env vars are **absent** from this workspace. |
| **Phase B — Merchant Web/PWA (`EXT-04`)** | **`BLOCKED`** | Merchant Web/PWA repository (`package.json`, web source) is **absent** from this workspace, and Phase B is strictly gated behind Phase A staging verification. |
| **Phase C — Rider Android Pickup QR / OTP** | **`BLOCKED`** | Strictly gated behind Phase A and Phase B staging verification. Zero Pickup QR/OTP UI, parsers, gateways, RPC calls, or `EN_ROUTE_TO_DROPOFF` cutover changes were implemented. |
| **Phase D — Integration & Cutover** | **`BLOCKED`** | Requires Phases A, B, and C implemented and verified in staging. |
| **Independent Work — `OD-10` Demo Mode Production Isolation** | **`COMPLETE` (Runtime + Physical `src/debug` / `src/release` Source-Set Isolation)** | Moved `NonProductionLocalVerificationGateway`, `LocalSimulationOffers`, `SwitchableDemoVerificationGateway`, and `DemoAwareRiderDispatchRepository` into `src/debug/`. Release compiles against `src/release/DemoModeVariantBridge` with zero mock verification or simulation offer classes, plus `BuildConfig.DEBUG` defense in depth across all entry points and 5 unit/Robolectric tests. |

---

## 2. Repositories Inspected & Workspace State

- **Available Repository:** **Awideg Rider Android** (workspace root, single-module `:app`, `namespace = "com.example"`, `applicationId = "com.aistudio.awideg.rider"`, Room DB `awideg_rider_db` v4).
- **Unavailable Repositories (not invented, not modified):**
  - Supabase Backend / SQL migrations / Edge Functions
  - Merchant Web/PWA (`EXT-04`)
  - Customer App
  - Admin Web (`EXT-06`)
- **Git / Working Tree:** `fatal: not a git repository (or any of the parent directories): .git` (no branch or commit metadata exists in this container).
- **CLI / Environment Check (names only; no secret values printed):**
  - Present: `/usr/local/bin/node`, `/usr/local/bin/npm`
  - Missing: `supabase`, `psql`, `docker`
  - Missing env vars matching `SUPABASE|POSTGRES|PGHOST|DATABASE_URL|STAGING|MERCHANT|KEYSTORE`: **none set**
  - `./Default Project/`: empty directory; `./.env.example` present (no root `.env`).
- **Existing Codebase Findings (Demo Mode Audit for `OD-10`):**
  - `RiderViewModel.factory()` previously hardcoded `enableDemoModeSwitch = true` for all build types including `release`.
  - `MainActivity.kt` previously passed `onToggleDemoMode = viewModel::setDemoModeEnabled` unconditionally.
  - `PreferencesManager.kt`, `DemoModeController.kt`, `RiderServiceProvider.kt`, and `AwidegViewModel.kt` previously lacked `BuildConfig.DEBUG` gating.
  - `NonProductionLocalVerificationGateway.kt` and `LocalSimulationOffers.kt` previously lived in `app/src/main/java/com/example/data/mock/` (referenced only by `DemoModeController.kt` in `main`).

---

## 3. Files Created, Modified, and Deleted

**Modified (`BuildConfig.DEBUG` + `DemoModeVariantBridge` delegation):**
- `app/src/main/java/com/example/data/local/PreferencesManager.kt`
- `app/src/main/java/com/example/data/demo/DemoModeController.kt`
- `app/src/main/java/com/example/data/repository/RiderServiceProvider.kt`
- `app/src/main/java/com/example/ui/viewmodel/AwidegViewModel.kt`
- `app/src/main/java/com/example/ui/viewmodel/RiderViewModel.kt`
- `app/src/main/java/com/example/MainActivity.kt`

**Created (physical source-set isolation + tests + report):**
- `app/src/debug/java/com/example/data/mock/NonProductionLocalVerificationGateway.kt`
- `app/src/debug/java/com/example/data/mock/LocalSimulationOffers.kt`
- `app/src/debug/java/com/example/data/demo/DemoModeVariantBridge.kt`
- `app/src/release/java/com/example/data/demo/DemoModeVariantBridge.kt`
- `app/src/test/java/com/example/Od10DemoIsolationTest.kt` (5 Robolectric/unit tests)
- `docs/spec-01/SPEC-01-IMPL-EXECUTION-REPORT.md` (this report)

**Deleted (moved to `src/debug/`):**
- `app/src/main/java/com/example/data/mock/NonProductionLocalVerificationGateway.kt`
- `app/src/main/java/com/example/data/mock/LocalSimulationOffers.kt`

---

## 4. Database Migrations & API / RPC Changes

- **Database Migrations:** **NONE.** Room database remains `awideg_rider_db` version **`4`** (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4` unchanged; no Room v5).
- **Supabase RPCs / Backend APIs:** **NONE** (backend repository and staging credentials unavailable).
- **Merchant Web/PWA:** **NONE** (repository unavailable).

---

## 5. Security Controls Implemented (`OD-10`)

1. **Physical Source-Set Removal from Release:** `NonProductionLocalVerificationGateway`, `LocalSimulationOffers`, `SwitchableDemoVerificationGateway`, and `DemoAwareRiderDispatchRepository` exist **only** in `app/src/debug/`. `app/src/release/java/com/example/data/demo/DemoModeVariantBridge.kt` unconditionally returns `emptyList()`, `UnwiredBackendVerificationGateway(isOnlineProvider)`, and the production repository.
2. **`PreferencesManager`:** When `allowDemoMode == false` (default `BuildConfig.DEBUG`), `preferencesFlow` and `demoModeEnabledFlow` always report `false`, and `setDemoModeEnabled(true)` clears `DEMO_MODE_ENABLED` to `false`.
3. **`DemoModeController`:** Zero references to mock/simulation classes in `src/main`; delegates strictly through `DemoModeVariantBridge` and enforces `allowDemoMode: Boolean = BuildConfig.DEBUG`.
4. **`RiderServiceProvider`:** `createDispatchRepository()` and `createVerificationRepository()` ignore `enableDemoModeSwitch = true` when `allowDemoMode == false`.
5. **`AwidegViewModel`:** When `allowDemoMode == false`, `setDemoModeEnabled(true)` refuses to enable Demo Mode or seed demo notification fixtures and clears any pre-existing flag/fixtures.
6. **`RiderViewModel` & `factory()`:** Replaced hardcoded `enableDemoModeSwitch = true` with `BuildConfig.DEBUG`, passed `allowDemoMode = BuildConfig.DEBUG`, and forced `demoModeEnabled = false` / `demoActiveCredentials = null` when disallowed.
7. **`MainActivity`:** Passes `onToggleDemoMode = null` and `demoModeEnabled = false` to `ProfileSettingsScreen` on non-debug builds.

**Verified Release Compiled Bytecode (`app/build/intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes`):**
- Present: `DemoModeController.class`, `DemoModeVariantBridge.class`, `PreferencesManager$setDemoModeEnabled$1/2.class`, `AwidegViewModel$setDemoModeEnabled$1.class`, `DemoModeUiKt.class`.
- Absent (0 matches): `NonProductionLocalVerificationGateway`, `LocalSimulationOffers`, `SwitchableDemoVerificationGateway`, `DemoAwareRiderDispatchRepository`.

---

## 6. Tests Executed & Exact Results

Command:
```bash
./gradlew :app:testDebugUnitTest --console=plain
```
Result: **`BUILD SUCCESSFUL in 1m 12s`** (exit code `0`)

XML summary parsed from `app/build/test-results/testDebugUnitTest/TEST-*.xml`:
```text
TOTAL suites=54 tests=266 failures=0 errors=0 skipped=0
```

Passing tests in `TEST-com.example.Od10DemoIsolationTest.xml`:
1. `production PreferencesManager always reports false and clears persisted demo flag` (`FAIL=0`)
2. `production DemoModeController blocks simulation offers and mock verification gateway` (`FAIL=0`)
3. `production RiderServiceProvider ignores enableDemoModeSwitch even when passed true` (`FAIL=0`)
4. `production RiderViewModel suppresses demo credentials even when flow emits true` (`FAIL=0`)
5. `production AwidegViewModel refuses to enable Demo Mode or seed demo notifications` (`FAIL=0`)

---

## 7. Build Commands & Exact Results

- `./gradlew :app:compileDebugKotlin --console=plain` → **`BUILD SUCCESSFUL in 9s`** (9 actionable tasks: 2 executed, 7 up-to-date)
- `./gradlew :app:compileReleaseKotlin --console=plain` → **`BUILD SUCCESSFUL in 5s`** (9 actionable tasks: 2 executed, 7 up-to-date)
- `./gradlew :app:assembleDebug --console=plain` → **`BUILD SUCCESSFUL in 14s`** (39 actionable tasks: 3 executed, 36 up-to-date)
- `./gradlew :app:testDebugUnitTest --console=plain` → **`BUILD SUCCESSFUL in 1m 12s`** (33 actionable tasks: 5 executed, 28 up-to-date)

*(Signed `:app:assembleRelease` was not executed because release keystore/signing env vars are not configured in this container.)*

---

## 8. Unresolved Issues & Risks

1. **Missing Supabase Backend Repo & Staging Access (Critical Blocker):** Blocks Phase A and transitively blocks Phases B, C, and D.
2. **Missing Merchant Web/PWA (`EXT-04`) Repo (Critical Blocker):** Blocks Phase B and transitively blocks Phases C and D.
3. **Remaining Low-Risk Test Fixture Helpers in `src/main`:** `LocalOfferDataSource` (empty-by-default container used by `LocalRiderDispatchRepository`) and `SharedNotificationFixtures` (referenced by `AwidegRepository` to hide/delete legacy fixture IDs) remain in `src/main`; neither can fabricate verification success or dispatch offers in release builds.
4. **No `.git` Metadata:** Working tree diff/branch cannot be inspected via Git in this environment.
5. **Pre-existing Deprecation Warnings:** `AndroidRiderLocationProviderTest.kt:78-79` (`setLastKnownLocation`).

---

## 9. Forbidden Changes Verification

- Customer delivery QR / `DEC-11` OTP behavior modified? **NO**
- Room v4 schema changed or Room v5 introduced? **NO**
- Database identity (`awideg_rider_db`) changed? **NO**
- One-active-delivery rule changed? **NO**
- Offline Pickup confirmation added? **NO**
- Unrelated backend features or UI screens modified? **NO**
- New dependencies added? **NO**
- Existing architecture replaced? **NO**
- Existing tests removed? **NO** (`261` → `266` tests)
- Proposed APIs falsely implemented or substituted for a staging backend? **NO**

---

## 10. Next Phase Prerequisites

To unblock execution in the required order:
1. **Unblock Phase A (Supabase Backend):** Provide access to the Supabase backend repository (SQL migrations, RPCs, RLS policies, existing Customer verification & delivery lifecycle definitions) plus staging environment credentials/CLI access (and a server-side secret configured for HMAC-hashed Pickup OTPs).
2. **Unblock Phase B (Merchant Web/PWA `EXT-04`):** Provide the Merchant Web/PWA repository once Phase A passes staging acceptance tests.
3. **Unblock Phase C (Rider Android Pickup QR/OTP):** Authorize Phase C after Phases A and B are verified end-to-end in staging.
4. **Unblock Phase D (Integration & Cutover):** Execute full cross-repo end-to-end tests and enable the `OD-04` backend hard-block on `advance_delivery_stage(..., 'EN_ROUTE_TO_DROPOFF')`.
