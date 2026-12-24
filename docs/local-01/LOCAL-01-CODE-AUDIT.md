# LOCAL-01 — Evidence-Based Code Audit (`Awideg Rider`)

**Date:** 2026-12-24  
**Scope:** Existing single-module `:app` project (`namespace = com.example`, `applicationId = com.aistudio.awideg.rider`).  
**Constraints preserved:** No dependency upgrades, no Room schema changes (`awideg_rider_db` v4, schemas `1.json`–`4.json`), no API contract changes, no secrets printed.

---

## 1. Executive Summary

| Area | Status | Key Finding |
|---|---|---|
| **Task A — Coroutine Cancellation (`ExceptionalOutboxSyncWorker`)** | **FIXED** | `doWork()` caught `Exception` and converted `CancellationException` into `Result.retry()`. Fixed to rethrow `CancellationException` and log only safe exception simple class names. |
| **Task B — Lifecycle Protection (`DeliveryLifecycleEngine`)** | **FIXED** | `applyServerCancellation(...)` was `public` with 0 production callers (tests only). Narrowed to `internal`. |
| **Task C — Demo / Mock Isolation** | **FIXED (partial release-level item remains)** | (1) `DemoAwareRiderDispatchRepository.advanceDeliveryStage` and `reportCodCashCollected` delegated to `prodRepository` even when Demo Mode was ON — fixed. (2) `AwidegViewModel.setDemoModeEnabled(true)` seeded `SharedNotificationFixtures` (including fabricated `#AWD-1042` delivery assignment) into the shared Room `notifications` table where it persisted after turning Demo Mode OFF — fixed with DataStore flag, defensive filter, and targeted cleanup. Moving mock classes to `debug/` remains **deferred** pending owner decision on whether Demo Mode stays available in release builds. |
| **Task D — Pickup QR Verification (`ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`)** | **DOCUMENTED GAP (DEC-06 BLOCKED)** | Currently a tap-only transition with no QR/server verification. Not modified because DEC-06 contract is not yet frozen. Proposal included below. |
| **Task E — Supabase Integration Audit** | **AUDITED (NO CONTRACT CHANGES)** | Client uses a public publishable client key (not service-role). All Supabase repositories/uploaders rethrow `CancellationException`. Production Stage 8 delivery verification remains unwired (`UnwiredBackendVerificationGateway`). |

---

## 2. Task A — Coroutine Cancellation & Background Work Audit

- **`data/sync/ExceptionalOutboxSyncWorker.kt`**
  - **Before:** `catch (_: Exception) { Result.retry() }` swallowed `CancellationException` (violating structured concurrency) and gave zero diagnostic signal on unexpected exceptions.
  - **After:** Explicitly rethrows `CancellationException`, logs `io::class.java.simpleName` on `IOException`, logs `ex::class.java.simpleName` on other `Exception` (no PII, IDs, notes, or payloads), and returns `Result.retry()` so pending DEC-12 outbox rows are never lost or deleted.
  - **Scheduler:** `WorkManagerExceptionalOutboxSyncScheduler` uses `NetworkType.CONNECTED`, `ExistingWorkPolicy.KEEP`, and exponential backoff (30s initial). Safe no-op if WorkManager is uninitialized.
- **Verified other catch blocks across audited paths:**
  - `LocalDeliveryVerificationRepository.safeGatewayCall`: already rethrows `CancellationException`.
  - `SupabaseRiderAuthRepository`, `SupabaseRiderOnboardingRepository`, `SupabaseDispatchGateway`, `SupabaseRiderLocationUploader`, `SupabaseCodSettlementGateway`, `SupabaseCodDepositGateway`: all already rethrow `CancellationException`.
  - `LiveTrackingController`: already rethrows `CancellationException`.
  - `RiderViewModel.reconcileActiveDelivery`: already rethrows `CancellationException`.

---

## 3. Task B — Delivery Lifecycle Protection

- **`domain/DeliveryLifecycleEngine.kt`**
  - Full repository call-graph scan confirmed `applyServerCancellation(...)` had **zero** production callers and **two** test calls in `DeliveryLifecycleEngineTest.kt` (same `:app` module).
  - Visibility narrowed from `public` to `internal`.
  - `transition(...)` rejects any local transition to `CANCELLED` (`INVALID_STAGE_PROGRESSION`).
  - `advance(...)` follows `nextStage(...)` which never produces `CANCELLED`.
  - `toCompletedDelivery(...)` requires `stage == DELIVERED` and non-null `completedAtMillis`.
- **Single-active-delivery rule:** Enforced by `RiderDeliveryDao.countActiveDeliveries()`, transactional guards in `LocalRiderDispatchRepository.acceptOffer()`, and server-authoritative reconciliation in `SupabaseRiderDispatchRepository.reconcileActiveDelivery()`.
- **Verification requirement:** `DELIVERED` transitions are blocked in `RiderViewModel.advanceToNextStage()`, `RiderViewModel.advanceDeliveryStage()`, `LocalRiderDispatchRepository.advanceDeliveryStage()`, and `SupabaseRiderDispatchRepository.advanceDeliveryStage()`.

---

## 4. Task C — Demo & Mock Call-Graph Audit

| Symbol | Production (`app/src/main`) Callers | Test (`app/src/test`) Callers | Assessment |
|---|---|---|---|
| `LocalSimulationOffers` | `DemoModeController.createOffersForOnlineIdle(...)` only (guarded by `demoEnabled == true`) | `LocalRiderDispatchAndEarningsRepositoryTest`, `RiderEndToEndIntegrationTest` | Intentional Demo Mode fixture. **Kept in `main`** to avoid breaking supported Demo Mode. |
| `NonProductionLocalVerificationGateway` | `SwitchableDemoVerificationGateway` inside `DemoModeController.kt` only (guarded by `isDemoEnabledProvider() == true`; returns `UnwiredBackendVerificationGateway` when `false`) | `DeliveryVerificationRepositoryTest`, `CodCashReportingRepositoryTest`, `LocalRiderDispatchAndEarningsRepositoryTest`, `RiderEndToEndIntegrationTest` | Intentional Demo Mode simulator. **Cannot** authorize production verification when Demo Mode is OFF or when `enableDemoModeSwitch = false` (e.g., `ExceptionalOutboxSyncWorker`). |
| `SharedNotificationFixtures` | `AwidegRepository.seedInitialDataIfNeeded(...)` (called with `seedFixtures = false` from `AwidegViewModel.init`, and `seedFixtures = true` from `AwidegViewModel.setDemoModeEnabled(true)`) | `NotificationPersistenceTest`, `RiderDatabaseIsolationAndMigrationTest`, `NotificationPreferencesTest` | **Leak identified & fixed:** Contained fabricated delivery assignment `#AWD-1042` (`ord_live_1042`). When Demo Mode was enabled then disabled, the row stayed permanently in the shared Room `notifications` table. Now flagged via DataStore (`demo_fixtures_seeded`), hidden defensively whenever Demo Mode is OFF, and deleted on Demo Mode disable without touching real notifications or requiring a Room migration. |

**Additional isolation leak identified & fixed in `DemoModeController.kt`:**
- `DemoAwareRiderDispatchRepository.advanceDeliveryStage(...)` and `reportCodCashCollected(...)` previously delegated directly to `prodRepository` (`SupabaseRiderDispatchRepository`) even while Demo Mode was ON — risking sending a local `del_UUID` demo delivery ID to live Supabase RPC `advance_delivery_stage`. Both now route to `currentDemoRepository()` when Demo Mode is ON.

**Why mocks were NOT moved to `debug/` in this phase:**
- `ProfileSettingsScreen` exposes the Demo Mode toggle in `main` (both debug and release variants). Moving `LocalSimulationOffers` / `NonProductionLocalVerificationGateway` to `debug/` would either break release compilation or silently disable Demo Mode in release builds, which requires an explicit owner decision.

---

## 5. Task D — Pickup Verification Security Audit (`DEC-06`, Blocked)

### Current Verified Behavior (Security Gap)
- **UI:** `RiderDeliveriesScreen.kt` (`deliveries_advance_stage_btn`, lines 764–783) and `RiderHomeScreen.kt` (`rider_advance_stage_btn`, lines 927–941) render a single tap button invoking `onAdvanceDeliveryStage` -> `RiderViewModel.advanceToNextStage()`.
- **Domain:** `DeliveryLifecycleEngine.nextStage(ARRIVED_AT_PICKUP)` returns `EN_ROUTE_TO_DROPOFF`.
- **Repository:** `SupabaseRiderDispatchRepository.advanceDeliveryStage(EN_ROUTE_TO_DROPOFF)` calls RPC `advance_delivery_stage(p_delivery_id, 'EN_ROUTE_TO_DROPOFF')` with **no** merchant pickup QR/token proof.
- **Customer QR separation:** Existing `DeliveryQrPayloadParser` and `DeliveryVerificationModels` are explicitly scoped to customer delivery confirmation (`awideg://delivery-verify` / `awideg_delivery_proof`), and **must not** be reused for pickup.
- **Reusable hardware component:** `QrFrameDecoder` and `CameraQrPreview` in `ui/components/QrCodeScannerView.kt` are payload-agnostic and can be reused once DEC-06 is frozen.

### Minimum Proposal (Do Not Implement Until DEC-06 Approved)
1. Define a dedicated Merchant-to-Rider pickup QR domain model and parser (strictly separate URI authority/JSON `type`, version, order/delivery binding, opaque token validation).
2. Add a separate server RPC (or explicit operation discriminator) that validates single-use/expiring merchant-issued pickup tokens server-side and atomically transitions `ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`.
3. Define fallback/exception handling when a merchant QR cannot be scanned (e.g., merchant OTP or support escalation, analogous to DEC-12 — never client-side bypass).
4. Gate the `ARRIVED_AT_PICKUP` UI action in `RiderHomeScreen` and `RiderDeliveriesScreen` behind the new pickup verification screen once the server contract is deployed.

### Required Owner Decisions Before Implementation
- Exact QR format, discriminator/authority, token TTL, and single-use semantics.
- Backend RPC name, parameters, response shape, and error codes (including idempotency key support).
- Whether a manual OTP fallback or exception flow is permitted at pickup.
- Whether `advance_delivery_stage` on the backend will reject `EN_ROUTE_TO_DROPOFF` without a verified pickup proof.

---

## 6. Task E — Supabase Integration Audit

- **Client construction:** Single shared `SupabaseClient` created in `SupabaseRiderAuthRepository.createDefaultClient()` with `Auth`, `Postgrest`, `Storage`, and `Realtime` installed (`supabase-bom:3.5.0`, no dependency upgrades).
- **Credential source:** `data/config/SupabaseConfig.kt` contains the project URL and a **public publishable client key** (prefix verified; **not** a service-role secret; values omitted here). Note: moving config to BuildConfig/`.env` is recommended for multi-environment builds (staging vs. prod) in a future owner-approved task.
- **Auth & session:** `SupabaseRiderAuthRepository.currentSession()` maps `SessionStatus` safely; `fetchRiderProfile()` filters by authenticated `userId` (`eq("id", userId)`), relying on Supabase RLS on `public.riders` for server-side enforcement.
- **Dispatch (`data/dispatch/`):** `SupabaseDispatchGateway` calls `get_current_offer`, `accept_offer`, `decline_offer`, `advance_delivery_stage`, `get_active_delivery`. `SupabaseDispatchRealtimeSource` subscribes to `public.delivery_offers` filtered by `rider_id`, ignores row payloads (always re-fetches via RPC), and unsubscribes/removes channel inside `withContext(NonCancellable)` on cleanup. `SupabaseOfferSource` stops on offline, sign-out, non-`ACTIVE`, demo mode, background, or `ON_DELIVERY`.
- **Live location (`SupabaseRiderLocationUploader.kt`):** Checks active session before calling `report_rider_location` / `clear_my_location`, maps errors safely without logging coordinates/IDs/tokens, rethrows `CancellationException`. `LiveTrackingController` discards mock GPS fixes, enforces backoff, and stops on `NotActive` or `Unauthenticated`.
- **COD Balance & Deposits (`data/cod/`):**
  - `SupabaseCodSettlementGateway`: `get_my_cod_summary`, `get_my_cod_ledger` (in-memory only, integer `Long` centimes, rethrows `CancellationException`).
  - `SupabaseCodDepositGateway`: `get_cod_deposit_instructions`, `submit_cod_deposit_claim`, `get_my_cod_claims`, and `cod-receipts` Storage upload with `upsert = false` (no delete/overwrite).
- **Room cache consistency:** `SupabaseRiderDispatchRepository.reconcileActiveDelivery()` reconciles local active delivery on launch, resume, and `ALREADY_HAS_ACTIVE_DELIVERY`. Network errors never cancel local deliveries.
- **Known local-only gaps in production:**
  - Stage 8 delivery verification (`verify_delivery`, `get_verification_attempt`, `report_exceptional_delivery`, `get_delivery_resolution`) is **not wired** (`UnwiredBackendVerificationGateway`).
  - `SupabaseRiderDispatchRepository.reportCodCashCollected(...)` updates Room only.
  - `LocalRiderEarningsRepository` and `SupabaseRiderDispatchRepository.observeDeliveryHistory()` read Room only.
  - `LocalDeliveryVerificationRepository.cancelOfflinePendingAttempt(...)` checks Room only (no server resolution pull).
  - `AwidegRepository` stores display profile/notifications locally only.
  - `SupportConfig.SUPPORT_PHONE` is `null` (call-support button stays hidden).

---

## 7. UI, Accessibility & Performance Review (Read-Only Observations)

- **State & UDF:** `MainActivity` collects flows with `collectAsStateWithLifecycle()`. `RiderDeliveriesScreen` and `RiderHomeScreen` use `LazyColumn` with stable keys (`key = { it.deliveryId }`) for history lists and `widthIn(max = 600.dp)` for adaptive layout.
- **Touch targets & TalkBack:** Audited buttons (`deliveries_advance_stage_btn`, `deliveries_verify_delivery_btn`, `deliveries_retry_verification_btn`, `deliveries_retry_exceptional_sync_btn`, `rider_advance_stage_btn`, `rider_verify_delivery_btn`) enforce `>= 48.dp` height and meaningful text labels with decorative icons properly marked `contentDescription = null`.
- **Minor non-blocking compiler warnings observed:**
  - `CodCashBalanceCard.kt:720`: deprecated `Icons.Filled.ReceiptLong` (prefer `Icons.AutoMirrored.Filled.ReceiptLong`).
  - `QrCodeScannerView.kt:172`: deprecated `ImageAnalysis.Builder.setTargetResolution(...)`.
  - `SupabaseCodDepositGateway.kt:237` and `SupabaseDispatchGateway.kt:64`: unused `Unit` expression warning.
  - `AndroidRiderLocationProviderTest.kt:78-79`: deprecated `setLastKnownLocation`.
- **No speculative UI redesign was performed** (per LOCAL-01 scope constraints).

---

## 8. Release Readiness Audit

| Check | Actual Observed State |
|---|---|
| Variants | `debug` and `release` in `app/build.gradle.kts` (`namespace = com.example`, `applicationId = com.aistudio.awideg.rider`). |
| Minification / R8 | `isMinifyEnabled = false` in `release`. `app/proguard-rules.pro` currently contains only default template comments — **do not enable R8** until `kotlinx.serialization`, Supabase/Ktor, Room, ZXing, and CameraX keep rules are defined and tested on a built APK/AAB. |
| Signing config | Preserved intact (`release` reads `KEYSTORE_PATH` / default `my-upload-key.jks`, `STORE_PASSWORD`, `KEY_PASSWORD`; `debugConfig` uses `debug.keystore`). In this container: `KEYSTORE_DEFAULT=MISSING`, `KEYSTORE_PATH_ENV=UNSET`, `STORE_PASSWORD_ENV=UNSET`, `KEY_PASSWORD_ENV=UNSET`. |
| Secrets Gradle Plugin | Configured to read `.env` / `.env.example` (`.env` is absent in this container; `.env.example` has only commented placeholder). |
| Google Services | `missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN`. `app/google-services.json` is **MISSING** (needed later if FCM push notifications are added). |
| Mock inclusion in release | `LocalSimulationOffers`, `NonProductionLocalVerificationGateway`, and `SharedNotificationFixtures` remain in `app/src/main` because Demo Mode toggle is present in `main`. Owner decision required to gate Demo Mode behind `debug` source set or `BuildConfig.DEBUG`. |
| Release compilation | `:app:compileReleaseKotlin` **SUCCEEDED**; signed `:app:assembleRelease` **not runnable** in this environment due to missing upload keystore & signing env vars. |
| Git metadata | No `.git` directory present in this workspace (`fatal: not a git repository`). |
