# Awideg Rider — Phase R4.0: Implementation Roadmap & Risk Remediation Plan

> **Document Status:** Phase R4.0 Discovery & Phased Roadmap (`[PROPOSED DESIGN — Reconciled R4.1.8]`)  
> **Baseline:** R3.7 + R4.1.7 Local `DEC-12` Safeguards (`./gradlew :app:compileDebugKotlin` passes; `./gradlew :app:testDebugUnitTest` currently runs **142 tests with 140 passing and 2 pre-existing assertions failing** in `RiderHomeScreenTest` lines 526 and 585).  
> **Constraint:** Do **NOT** begin R4.2 backend/network implementation until remaining P0 decisions (`DEC-15`, `DEC-16`, `DEC-17` and open technical specs in `DEC-06`, `DEC-09`, `DEC-10`, `DEC-11`, `DEC-12`) in `r4-open-decisions.md` are signed off and reconciled with Awideg Customer, Merchant, and Admin.

---

## 1. Pre-R4.1 Baseline Technical Risk & Hardening Register (`[TECHNICAL RISK]`)

Before writing network or backend code in R4.1, address these verified defects present in the current R3.7 baseline:

| Risk ID | Finding (Verified on Disk) | Severity | Target Phase | Planned Remediation |
|---|---|---|---|---|
| **RISK-01** | **Unrecoverable `PENDING_SERVER_ACK` & Broken `"Switch to OTP"`:** `PendingVerificationCheckRequest` omits QR token/OTP; offline failure strands `PENDING_SERVER_ACK` and `"Switch to OTP"` hits `PendingAttemptConflict`. | **Critical** | R4.1 / R4.3 | Distinguish `LOCAL_UNSENT` vs. `IN_FLIGHT_AMBIGUOUS`; allow resending proof with same `idempotencyKey` or cancelling unsent attempt on `"Switch to OTP"`. |
| **RISK-02** | **Client-Generated `deliveryId`:** `LocalRiderDispatchRepository.acceptOffer` creates `"del_${UUID.randomUUID()}"`. | **Critical** | R4.2 | Require server-issued `deliveryId` & `orderId` from `POST /v1/rider/offers/{offerId}/accept`. |
| **RISK-03** | **Missing COD Cash-Collected Input UI:** `reportedCashCollectedCentimes` stays `null` (`UNKNOWN_UNREPORTED`) because Rider UI has no cash confirmation prompt. | **Critical** | R4.3 | Add mandatory COD cash confirmation/discrepancy input on `DeliveryVerificationScreen` and exceptional flow. |
| **RISK-04** | **Auto-Backup & Cleartext Exposure:** `AndroidManifest.xml` has `allowBackup="true"` with empty `backup_rules.xml` / `data_extraction_rules.xml`; `SafeHttpBitmapFetcher` allows `http://`. | **High** | R4.1 | Set `allowBackup="false"` (or exclude DB/prefs/tokens), add `network_security_config` disabling cleartext traffic, reject `http://`. |
| **RISK-05** | **Dual `AndroidConnectivityObserver` & Missing `VALIDATED` Check:** `AwidegViewModel` & `RiderViewModel.factory` register duplicate callbacks without `NET_CAPABILITY_VALIDATED`. | **High** | R4.1 | Share a single singleton `ConnectivityObserver` in `RiderServiceProvider` checking `NET_CAPABILITY_VALIDATED`. |
| **RISK-06** | **Foreground-Only Exceptional Outbox Sync (No WorkManager / No State 4–5 Sync):** R4.1.7 added initial-online + reconnect outbox retry inside `RiderViewModel.init`, but retry still stops when VM is inactive and Rider lacks State 4/5 backend resolution sync (`DEC-12`). | **High** | R4.3 | Migrate retry scheduling to `WorkManager` with `NetworkType.CONNECTED` and wire authoritative resolution sync/push. |
| **RISK-07** | **No Cancellation / Reassignment Transition:** `DeliveryLifecycleEngine.transition` leaves `DeliveryStage.CANCELLED` as a no-op. | **High** | R4.2 | Implement server-driven `CANCELLED` & `REASSIGNED` transitions clearing active delivery & verification state cleanly. |
| **RISK-08** | **Two Failing Pre-Existing Tests:** `RiderHomeScreenTest` lines 526 and 585 fail assertions on `Surface` `testTag` descendants (`140/142` pass). | **Medium** | R4.2 | Fix test/semantic hierarchy (`assertTextContains` with `useUnmergedTree = true` or merged semantics) cleanly as first R4.2 stabilization commit. |
| **RISK-09** | **Namespace vs. ApplicationId Split:** `applicationId = "com.aistudio.awideg.rider"`, `namespace = "com.example"`. | **Medium** | R4.1 | Verify Firebase `google-services.json`, deep-link intent filters, and R8 rules match `com.aistudio.awideg.rider` (or run dedicated package migration). |
| **RISK-10** | **Unused Mock `DeliveryChatSheet` & Unwired `AwidegInteractiveMap`:** `DeliveryChatSheet` generates fake auto-replies after 650ms. | **Low** | R4.2 / R4.4 | Exclude `DeliveryChatSheet` from production paths unless wired to real chat backend (`DEC-21`). |

---

## 2. Phased Implementation Roadmap (`[PROPOSED DESIGN]`)

### Phase R4.0 — Discovery & Contract Freeze *(Current Phase — Read-Only)*
- **Deliverables:** `docs/r4/` (`r4-architecture-overview.md`, `r4-business-rules.md`, `r4-api-contract-draft.md`, `r4-open-decisions.md`, `r4-data-model-and-sync.md`, `r4-implementation-roadmap.md`).
- **Exit Gate:** Owner sign-off on all **P0** decisions (`DEC-01`, `02`, `06`, `09`, `10`, `11`, `12`, `15`, `16`, `17`) and cross-app schema freeze across Customer, Rider, Merchant, Admin, and PostgreSQL.

### Phase R4.1 — Backend Core, Auth, Networking & Baseline Hardening
- **Backend / PostgreSQL:** Provision portable PostgreSQL schema (`riders`, `orders`, `delivery_offers`, `deliveries`, `delivery_proof_secrets`, `delivery_verification_attempts`, `exceptional_cases`, financial ledger tables) and `/v1/rider/auth/*`, `/v1/rider/me*` endpoints.
- **Rider App:**
  - Fix `RISK-04` (backup/TLS), `RISK-05` (singleton validated `ConnectivityObserver`), and `RISK-08` (2 `RiderHomeScreenTest` failures).
  - Uncomment/configure `Retrofit` + `Moshi` + `OkHttp` (and `BuildConfig.API_BASE_URL` via Secrets/build config, no hardcoded secrets).
  - Implement Rider login/session screen, encrypted JWT storage, token-refresh interceptor, `ACTIVE` KYC gate, and Rider profile sync.
  - Keep a build/flavor or DI toggle preserving local simulation tests (`RiderServiceProvider`) without mixing mock data into production builds.
- **Verification:** Auth/session Robolectric tests + OkHttp `MockWebServer` integration tests + `compile_applet`.

### Phase R4.2 — Real Dispatch, Offer Lease & Authoritative Delivery Lifecycle
- **Backend:** Implement dispatch candidate matching, short-lived `DeliveryOffer` creation, atomic `acceptOffer` / `declineOffer`, `POST /deliveries/{id}/stage`, and Merchant/Admin cancellation/reassignment events.
- **Rider App:**
  - Replace empty `LocalOfferDataSource` with network + FCM/WebSocket-triggered `OfferRepository` (`GET /offers/current`, `POST /offers/{id}/accept|decline`).
  - Adopt server-issued `deliveryId` and `orderId` (remove client UUID minting, `RISK-02`).
  - Implement `CANCELLED` / `REASSIGNED` handling (`RISK-07`) and `Room v4 -> v5` migration (`MIGRATION_4_5`) preserving `1_2`, `2_3`, `3_4`.
- **Verification:** Room `MIGRATION_4_5` Robolectric test + concurrent `409 Conflict` offer-accept tests.

### Phase R4.3 — Verification Gateway, COD Capture & `WorkManager` Outbox
- **Backend:** Implement idempotent `POST /v1/rider/deliveries/{id}/verify`, `GET /verifications/{idempotencyKey}` (`404 NOT_RECEIVED` semantics), `POST /exceptional`, and COD discrepancy flagging; align Customer QR generator (`DEC-10`).
- **Rider App:**
  - Replace `UnwiredBackendVerificationGateway` with `RemoteDeliveryVerificationGateway`.
  - Fix `PENDING_SERVER_ACK` offline retry & `"Switch to OTP"` cancellation (`RISK-01`).
  - Add COD cash-collected input UI (`RISK-03`) and `WorkManager` background sync for `exceptional_delivery_outbox` (`RISK-06`).
- **Verification:** End-to-end QR/OTP/Exceptional/Conflict state-machine Robolectric + `MockWebServer` tests.

### Phase R4.4 — Continuous GPS Telemetry, FCM Push & Notifications
- **Backend:** Implement `POST /v1/rider/telemetry/location`, FCM push dispatch (`OFFER`, `ORDER_CANCELLED`, `EXCEPTIONAL_RESOLVED`), and `/v1/rider/notifications`.
- **Rider App:**
  - Add `play-services-location` (`FusedLocationProviderClient`) + `FOREGROUND_SERVICE_LOCATION` (with Play-compliant foreground disclosure) active only while `ONLINE_IDLE` / `ON_DELIVERY`.
  - Wire FCM `FirebaseMessagingService` to wake offer/active-delivery sync (fetch authoritative `/v1` state on push).
  - Replace `SharedNotificationFixtures` with server notifications; remove unused `DeliveryChatSheet` mock (`RISK-10`) unless real chat is approved (`DEC-21`).

### Phase R4.5 — Financial Ledger, Payouts, COD Settlement & E2E Stabilization
- **Backend & Admin:** Implement `rider_earnings_ledger`, `cod_ledger_entries`, `cod_settlements`, `payout_batches`, and Admin reconciliation UI.
- **Rider App:**
  - Sync `RiderEarningsScreen` from `/v1/rider/earnings/summary` and add COD balance / payout history views while keeping `EarningsCalculator` centime formatting.
  - Run full cross-app staging E2E verification (Customer -> Merchant -> Rider -> Admin) before releasing to production and migrating Supabase Cloud Free -> Self-Hosted if scheduled.

---

## R4.1.9 Execution Update & Gate Status (2026-12-19)

- **Completed Locally in R4.1.9 (see `docs/r4.1/r4.1.9-risk-remediation-record.md`):**
  - `RISK-01` (`RESOLVED`), `RISK-04` (`RESOLVED`), `RISK-05` (`RESOLVED`), `RISK-08` (`RESOLVED`), `RISK-10` (`RESOLVED`).
  - `RISK-06` (`PARTIALLY MITIGATED`): WorkManager `2.10.0` background exceptional outbox retry implemented and tested; State 4/5 Backend resolution pull remains **`BLOCKED`**.
  - `RISK-07` (`PARTIALLY MITIGATED`): Server-only `applyServerCancellation()` domain helper added; live cancellation/reassignment sync remains **`BLOCKED`**.
- **Still Open / Blocked Before R4.2:**
  - `RISK-02` (`BLOCKED`): Backend-issued `deliveryId` (`EXT-01`).
  - `RISK-03` (`OPEN`): COD collection UX pending `DEC-15` / `DEC-16`.
  - `RISK-09` (`OPEN`): Intentional `namespace` vs. `applicationId` separation retained.
  - All `DEC-13`–`DEC-17`, external contracts (`EXT-01`–`EXT-08`), and Backend/Supabase/SQL work remain untouched.
- **Test Gate:** `./gradlew :app:compileDebugKotlin` PASSED; `./gradlew :app:testDebugUnitTest` — **152/152 passed, 0 failed**.
- **Next Step:** **STOP** — await owner review before starting `DEC-13` or `R4.2`.
