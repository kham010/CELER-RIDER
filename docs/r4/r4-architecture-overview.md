# Awideg Rider — Phase R4.0: Architecture Overview

> **Document Status:** Phase R4.0 Read-Only Architecture & Business-Rules Discovery  
> **Scope:** Awideg Rider Android (`com.aistudio.awideg.rider`) and its future integration boundary with the shared Awideg backend.  
> **Important Note:** No shared Awideg architecture or `C1.2` specification files exist in this workspace, and the Customer, Merchant, and Admin repositories are outside this workspace. Cross-application behaviors are explicitly marked `[EXTERNAL APPLICATION DEPENDENCY]` or `[PROPOSED DESIGN]`.

---

## Classification Legend

Every architectural statement in the `docs/r4/` specification uses one of the following classifications:

- `[VERIFIED CURRENT IMPLEMENTATION]` — Verified directly in the R3.7 Rider codebase on disk.
- `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` — Provided as baseline platform direction for R4.0 discovery.
- `[PROPOSED DESIGN]` — Recommended architecture/contract pending owner review and cross-app reconciliation.
- `[UNRESOLVED BUSINESS DECISION]` — Product, operational, financial, or legal rule requiring owner/stakeholder decision.
- `[EXTERNAL APPLICATION DEPENDENCY]` — Behavior owned by Customer Android, Merchant Web/PWA, Admin Web, or unverified backend specs.
- `[TECHNICAL RISK]` — Concrete defect, gap, or architectural hazard identified in the current baseline or future integration.

---

## 1. Platform Boundaries & Workspace Isolation

- `[VERIFIED CURRENT IMPLEMENTATION]` Awideg Rider is an independent Android application (`applicationId = "com.aistudio.awideg.rider"`, `namespace = "com.example"`, Room DB `awideg_rider_db` v4, DataStore `awideg_prefs`).
- `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` The Awideg platform comprises four separate client applications communicating with **one shared backend**, **one shared PostgreSQL database**, and a **versioned `/v1` API**:
  1. **Awideg Customer** (separate Android app) — `[EXTERNAL APPLICATION DEPENDENCY]`
  2. **Awideg Rider** (this Android app) — `[VERIFIED CURRENT IMPLEMENTATION]`
  3. **Awideg Merchant** (separate Web/PWA app) — `[EXTERNAL APPLICATION DEPENDENCY]`
  4. **Awideg Admin** (separate Web app) — `[EXTERNAL APPLICATION DEPENDENCY]`
- `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` Initial development/testing targets **Supabase Cloud Free**, while preserving strict portability to **Supabase Self-Hosted** on a private VPS/server (standard PostgreSQL, standard JWT auth, standard HTTP REST/RPC/Realtime patterns, avoiding proprietary cloud lock-in).
- **Project Preservation Boundary:** Rider must remain a standalone Android workspace. Customer screens/logic must never be copied into Rider, and Rider's Moroccan Zellige visual identity, FR/EN/AR RTL localization, and local-first domain engines must be preserved.

---

## 2. Verified Current Rider Baseline (R3.7 + R4.1.7 Local `DEC-12`)

- `[VERIFIED CURRENT IMPLEMENTATION]` **Single-Module Clean-ish MVVM Architecture (`app/src/main/java/com/example/`):**
  - **UI Layer:** Jetpack Compose (Material 3, Navigation Compose `2.8.9` with string routes in `RiderRoutes`: `welcome`, `home`, `deliveries`, `earnings`, `profile`, `delivery_verification`), `RiderViewModel` (dispatch, active delivery, verification, initial-online + reconnect outbox sync added in R4.1.7, earnings, location), `AwidegViewModel` (profile prefs, legacy notification import, notification inbox).
  - **Domain Layer:** Pure Kotlin engines — `DeliveryLifecycleEngine`, `EarningsCalculator`, `OfferExpirationEvaluator`, `NotificationPreferencesPolicy`, `DeliveryQrPayloadParser`, `DeliveryOtpValidator`, `VerificationFingerprint`, plus repository/gateway/location interfaces (`RiderDispatchRepository`, `RiderEarningsRepository`, `DeliveryVerificationRepository`, `DeliveryVerificationGateway`, `RiderLocationProvider`) and R4.1.7 `CONNECTIVITY_UNAVAILABLE` + `isAwaitingBackendResolution` / `eventId` outbox semantics.
  - **Data Layer:** Room v4 (`RiderDatabase`: `notifications`, `rider_deliveries`, `delivery_verifications`, `exceptional_delivery_outbox`), DataStore (`PreferencesManager`), `LegacyDatabaseImporter` (imports non-`PROMO` notifications from legacy SQLite `"awideg"`), `AndroidRiderLocationProvider` (`LocationManager.getLastKnownLocation`), `AndroidConnectivityObserver`, `LocalDeliveryVerificationRepository` (with R4.1.7 `safeGatewayCall()` and outbox duplicate/bypass guards), manual DI (`RiderServiceProvider`).
- `[VERIFIED CURRENT IMPLEMENTATION]` **What Is Simulated or Unwired Today:**
  - `RiderServiceProvider.createDispatchRepository` initializes `LocalOfferDataSource(emptyList())` (no live or polled offers in production; `LocalSimulationOffers` is test/demo-only).
  - `RiderServiceProvider.createVerificationRepository` injects `UnwiredBackendVerificationGateway`, which always returns `VerificationGatewayOutcome.NetworkError`.
  - No authentication (`DEC-01`/`DEC-02`), no `DEC-06` restaurant pickup QR scanning (stage advances locally on tap), no State 4/5 backend resolution sync for exceptional cases, no HTTP REST client (Retrofit/OkHttp/Moshi/Play Services Location/Firebase are commented out in `app/build.gradle.kts`), no FCM push, no `WorkManager`, and no server location upload.
  - `AwidegInteractiveMap.kt` and `DeliveryChatSheet.kt` (local auto-reply mock) exist in `ui/components/` but are unused by Rider screens.

---

## 3. Target Rider-to-Backend Architecture `[PROPOSED DESIGN]`

```
+-------------------------------------------------------------------+
|                     AWIDEG RIDER ANDROID APP                      |
|                                                                   |
|  [Compose UI: Home / Deliveries / Verification / Earnings / Prof] |
|                 |                                                 |
|         [RiderViewModel]  (+ unified AppSession / Auth state)     |
|                 |                                                 |
|  +--------------+---------------+-------------------------------+ |
|  | Domain Layer (Preserved)     | Device Services               | |
|  | - DeliveryLifecycleEngine    | - CameraX + ZXing QR Scanner  | |
|  | - DeliveryQrPayloadParser    | - Foreground Location Service | |
|  | - DeliveryOtpValidator       | - WorkManager (Outbox/Sync)   | |
|  | - EarningsCalculator         | - FCM Push Receiver           | |
|  +--------------+---------------+-------------------------------+ |
|                 |                                                 |
|  [Repositories: Offline-First Cache + Server-Authoritative Sync]  |
|   - Room (awideg_rider_db): authoritative mirror + outbox         |
|   - Encrypted Token Storage (Session/Refresh JWTs)                |
|   - Network Client (OkHttp/Retrofit -> /v1 API over HTTPS)        |
+---------------------------------+---------------------------------+
                                  | HTTPS (JWT + Idempotency-Key)
                                  v
+-------------------------------------------------------------------+
|                   SHARED AWIDEG BACKEND (/v1 API)                 |
|  [Supabase Portable Architecture: Cloud Free -> Self-Hosted VPS]  |
|                                                                   |
|  - Auth & Rider Gate (JWT verification, role=rider, status=ACTIVE)|
|  - Dispatch & Assignment Engine (Geo eligibility, atomic leases)  |
|  - Delivery State Authority (Pickup, Dropoff, Cancel, Reassign)   |
|  - Verification Authority (QR token/OTP issuance & single-use)    |
|  - Financial & COD Ledger (BIGINT centimes, COD, Earnings, Payout)|
|  - Telemetry Ingestion & Realtime Fanout (FCM + Realtime stream)  |
+---------------------------------+---------------------------------+
                                  |
                                  v
+-------------------------------------------------------------------+
|               CENTRAL POSTGRESQL DATABASE (Single SoT)            |
|  orders, deliveries, delivery_offers, riders, verification_proofs,|
|  exceptional_cases, cod_ledger_entries, rider_earnings_ledger,    |
|  payout_batches, rider_locations, audit_events                    |
+-------------------------------------------------------------------+
     ^                            ^                            ^
     |                            |                            |
[Customer Android]         [Merchant Web/PWA]           [Admin Web]
[EXTERNAL APP DEP]         [EXTERNAL APP DEP]       [EXTERNAL APP DEP]
```

---

## 4. Component Responsibilities & Trust Boundaries

### Trust Boundaries `[PROPOSED DESIGN]`
1. **Rider Device Boundary (Untrusted Client):**
   - The Rider app is a **thin, offline-resilient execution client**, never the source of truth for money, identity, assignment ownership, cancellation, or delivery completion.
   - Local Room data is either a **server-synced cache** (`rider_deliveries`, earnings, notifications) or an **unconfirmed client intent/outbox** (`PENDING_SERVER_ACK`, `exceptional_delivery_outbox`, buffered telemetry).
   - Client clocks (`System.currentTimeMillis()`) are untrusted for financial cutoffs, offer expiration enforcement, or proof TTLs; the backend timestamp is authoritative.
2. **Backend API `/v1` Boundary (Authoritative Enforcement Layer):**
   - Validates JWT identity (`sub` -> `riderId`), role claim, and rider operational status (`ACTIVE` vs. `SUSPENDED` / `PENDING_APPROVAL`).
   - Enforces assignment ownership (`delivery.rider_id == auth.rider_id`), single-active-delivery locks, atomic offer leases, transition state machines, verification token validity, and idempotency deduplication.
   - Performs all database writes through transactional `/v1` API endpoints or controlled RPCs—Rider must **not** write directly to sensitive PostgreSQL tables via raw client-side PostgREST mutations.
3. **Cross-App Boundaries `[EXTERNAL APPLICATION DEPENDENCY]`:**
   - **Customer App:** Places orders, views live tracking, displays backend-issued delivery QR/OTP. Must **never** generate verification tokens locally or expose restaurant-sharing QRs as delivery proof.
   - **Merchant App:** Confirms order readiness and restaurant pickup handoff.
   - **Admin Web:** Approves/suspends riders, resolves backend `exceptional_cases` (`OPEN_PENDING_REVIEW`; corresponding locally to Rider `PENDING_SYNC` -> `SYNCED` with `supportCaseId`) and `SERVER_CONFLICT_PENDING_RESOLUTION` cases (`5-state DEC-12 separation`: State 3 `SYNCED` ingestion ack never marks `DELIVERED` or releases Rider until State 4/5 authoritative resolution syncs back), reconciles COD cash handovers, and issues payouts.

### Portable Backend Strategy (Supabase Cloud Free -> Self-Hosted) `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` / `[PROPOSED DESIGN]`
- Use standard **PostgreSQL** schemas, constraints, and transactional SQL functions/endpoints.
- Use standard **JWT Bearer authentication** validated at the API gateway/service layer.
- Expose a clean **versioned REST/JSON `/v1` contract** (`OkHttp`/`Retrofit` on Android) behind a single configurable base URL rather than scattering Supabase client SDK table queries across Android repositories.
- Use **FCM** for background wake-up/dispatch push (carrying opaque IDs/hints; client fetches authoritative state over `/v1`), and optional standard **WebSockets/SSE** for foreground offer/state updates so migrating off Supabase Cloud Free to self-hosted Supabase or another host requires zero Android domain changes.

---

## 5. High-Level End-to-End Data Flows `[PROPOSED DESIGN]`

1. **Session & Readiness Flow:** Rider authenticates -> backend returns rider profile & approval status (`ACTIVE`) -> Rider registers FCM token -> Rider toggles `ONLINE_IDLE` -> Location Service starts foreground updates & uploads coordinates -> backend marks rider dispatch-eligible.
2. **Dispatch Flow:** Merchant marks order ready (`[EXTERNAL APPLICATION DEPENDENCY]`) -> Backend Dispatch Engine filters eligible online riders by distance/freshness -> creates short-lived `DeliveryOffer` -> pushes via Realtime/FCM -> Rider calls `POST /v1/rider/offers/{offerId}/accept` -> Backend atomically locks offer, creates `deliveries` row with server-generated `deliveryId`, returns `ActiveDelivery` -> Rider persists to Room.
3. **Execution & Telemetry Flow:** Rider advances `EN_ROUTE_TO_PICKUP -> ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF -> ARRIVED_AT_DROPOFF` via `POST /v1/rider/deliveries/{deliveryId}/stage` while foreground location batches stream to `POST /v1/rider/telemetry/location`.
4. **Verification & COD Completion Flow:** At dropoff, Rider enters/confirms collected cash (if COD) and scans backend-issued Customer QR (or enters OTP) -> Rider calls idempotent `POST /v1/rider/deliveries/{deliveryId}/verify` -> Backend validates proof + single-use + state -> marks delivery `DELIVERED`, records financial ledger + COD report -> returns `serverConfirmationId`. On prolonged outage/dispute, Rider queues `exceptional_delivery_outbox` (`WorkManager`) -> Admin resolves later.
5. **Earnings & Settlement Flow:** Backend ledger aggregates verified fees, tips, adjustments, and COD balances -> Rider fetches authoritative summaries (`GET /v1/rider/earnings/summary`) and payout records (`GET /v1/rider/payouts`).

---

## 6. Key Technical Risks Identified in Architecture Review

- `[TECHNICAL RISK]` **Dual `AndroidConnectivityObserver` & Missing Validation:** `RiderViewModel` and `AwidegViewModel` register separate callbacks without `NET_CAPABILITY_VALIDATED`, risking captive-portal false-online states and inconsistent UI banners.
- `[TECHNICAL RISK]` **Client-Generated `deliveryId`:** `LocalRiderDispatchRepository` generates `"del_${UUID.randomUUID()}"` locally, incompatible with multi-app PostgreSQL coordination.
- `[TECHNICAL RISK]` **Namespace vs. ApplicationId Split:** `namespace = "com.example"` while `applicationId = "com.aistudio.awideg.rider"`, creating risk of misconfigured ProGuard, `google-services.json`, or deep links during backend wiring.
- `[TECHNICAL RISK]` **Auto Backup & Cleartext Exposure:** `AndroidManifest.xml` currently permits `allowBackup="true"` with empty rules and `SafeHttpBitmapFetcher` accepts `http://` URLs.

---

## 7. R4.1.9 Technical Risk Remediation Addendum (2026-12-19)

See `docs/r4.1/r4.1.9-risk-remediation-record.md` for full evidence (`./gradlew :app:compileDebugKotlin` PASSED; `./gradlew :app:testDebugUnitTest`: **152/152 passed, 0 failed**).

- **`RISK-05` (`RESOLVED`):** Unified `ConnectivityObserver` via thread-safe `RiderServiceProvider.getConnectivityObserver(context)` with non-releasing handle wrapper; `AndroidConnectivityObserver.hasInternetAccess()` now requires `NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_VALIDATED`, and `!NET_CAPABILITY_CAPTIVE_PORTAL`.
- **`RISK-04` (`RESOLVED`):** `AndroidManifest.xml` now enforces `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, and `android:networkSecurityConfig="@xml/network_security_config"`, backed by explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`. `SafeHttpBitmapFetcher` enforces HTTPS-only URLs and rejects HTTPS->HTTP redirects.
- **`RISK-01` (`RESOLVED`):** Safe explicit offline cancellation (`cancelOfflinePendingAttempt`) preserves `attemptCount`/`remainingOtpAttempts` for `NETWORK_UNAVAILABLE` attempts; server-ambiguous `PENDING_SERVER_ACK` attempts lock QR↔OTP switching and preserve `idempotencyKey`.
- **`RISK-06` (`PARTIALLY MITIGATED`):** Added WorkManager `2.10.0` (`ExceptionalOutboxSyncWorker` + `WorkManagerExceptionalOutboxSyncScheduler`) for durable background retry with `NetworkType.CONNECTED`, exponential backoff, and `ExistingWorkPolicy.KEEP`. Authoritative Backend resolution pull (States 4/5) remains **`BLOCKED`** pending Backend APIs.
- **`RISK-07` (`PARTIALLY MITIGATED`):** Added server-only `DeliveryLifecycleEngine.applyServerCancellation()` while keeping local `transition(..., CANCELLED, ...)` rejected (`DEC-09`). Live cancellation/reassignment sync remains **`BLOCKED`** on `DEC-14` / `EXT-01` / `EXT-06`.
- **`RISK-08` (`RESOLVED`) & `RISK-10` (`RESOLVED`):** Fixed Compose semantics on `rider_home_connectivity_chip` and `rider_verification_exceptional_badge`; removed unused `DeliveryChatSheet.kt` and 5 unused chat keys in `SharedUiStrings.kt`.
- **`RISK-02` (`BLOCKED`):** Client-generated `deliveryId` isolated and guarded against blank IDs pending Backend dispatch API (`EXT-01`).
- **`RISK-03` (`OPEN`) & `RISK-09` (`OPEN`):** COD cash collection UX deferred pending `DEC-15`/`DEC-16`; `namespace = "com.example"` vs. `applicationId = "com.aistudio.awideg.rider"` retained intentionally to preserve `R` imports and Room schema export path.
