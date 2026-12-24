# SPEC-01 — Android Rider & Merchant Web/PWA Integration Plan (`DEC-06`)

> **Document Status:** `PROPOSED — SPEC ONLY (NOT APPROVED, NOT IMPLEMENTED)`  
> **Android Scope:** Reuses existing Kotlin, Jetpack Compose, CameraX, ZXing, `QrCodeScannerView.kt`, and Supabase Postgrest architecture.  
> **Merchant Scope:** Designed for the planned **Merchant Web/PWA (`EXT-04`)** — does **not** assume Merchant is an Android app.

---

## 1. Strict Separation from Customer Delivery QR (`DEC-10`)

| Layer | Customer Delivery Verification (`DEC-10`) | Merchant Pickup Verification (`DEC-06` — PROPOSED) |
|---|---|---|
| Domain Models | `DeliveryVerificationModels.kt` | New `PickupVerificationModels.kt` (`PickupQrPayloadParser`, `PickupVerificationOutcome`) |
| Gateway | `DeliveryVerificationGateway` | New `PickupVerificationGateway` (+ `SupabasePickupVerificationGateway`, `FakePickupVerificationGateway`) |
| Route | `RiderRoutes.DELIVERY_VERIFICATION` | New `RiderRoutes.PICKUP_VERIFICATION` |
| Screen | `DeliveryVerificationScreen.kt` | New `PickupVerificationScreen.kt` |
| Strings | `RiderStrings` (at 255-param limit) | New `PickupVerificationStrings.kt` (EN/AR/FR) via `Theme.kt` |
| Shared Hardware | `CameraQrPreview`, `QrFrameDecoder`, `ScannerViewfinderOverlay` (`QrCodeScannerView.kt`) | **Reused as-is** (payload-agnostic) |

---

## 2. Rider Android Architecture Proposal

### 2.1 Domain Models (`domain/pickup/PickupVerificationModels.kt` — PROPOSED)
- `ParsedPickupQrPayload(version: Int, token: String)` — **no customer PII, no client-trusted merchant/order ID**.
- `PickupQrParseResult`: `Valid(payload)` | `WrongOperationCustomerQr` (explicitly detects `awideg://delivery-verify` or `awideg_delivery_proof` to give a helpful message!) | `Malformed` | `UnsupportedVersion`.
- `PickupVerificationError`: `Unauthenticated`, `RiderNotActive`, `DeliveryNotFound`, `UnauthorizedRider`, `InvalidStage`, `OrderNotReady`, `InvalidToken`, `WrongDelivery`, `WrongMerchant`, `TokenExpired`, `TokenRevoked`, `TokenAlreadyUsed`, `PickupAlreadyCompleted`, `RateLimited(retryAfterSeconds?)`, `Network(isOffline: Boolean)`, `Unknown`.
- `PickupVerificationResult`: `Confirmed(confirmationId, deliverySnapshot, idempotentReplay)` | `Failure(error)`.
- `PickupVerificationGateway`:
  - `suspend fun confirmPickupByQr(deliveryId: String, token: String, idempotencyKey: String): PickupVerificationResult`
  - `suspend fun getPickupAttemptStatus(deliveryId: String, idempotencyKey: String): PickupAttemptStatusResult`

### 2.2 Room v4 Consideration (NO Unapproved Migration)
- **Recommended default for initial rollout:** Keep active pickup scan state **in memory** inside `PickupVerificationViewModel` (plus `SavedStateHandle` for `idempotencyKey` across process death/rotation — never persisting raw tokens!).
- Because `confirm_pickup_by_qr` returns the authoritative `ServerActiveDeliverySnapshot`, `SupabaseRiderDispatchRepository` updates the existing `rider_deliveries` table in **Room v4** with **zero schema migration**.
- If offline exception queueing (`OD-07`) is later approved for pickup, that will require a separate Room v5 migration specification and owner approval.

### 2.3 Screen States & ViewModel Events (`PickupVerificationScreen` — PROPOSED)
- **States:**
  - `CameraPermissionRequired` / `CameraPermissionPermanentlyDenied` (with rationale + open-app-settings button matching `LocationPermissionUi.kt` pattern).
  - `Scanning` (active CameraX preview + torch toggle + order number badge so Rider confirms which bag they are collecting).
  - `Submitting` (scanning paused; spinner; non-cancelable double-submit guard; holds stable `idempotencyKey`).
  - `PendingNetworkRetry` (offline or timeout; offers **Retry** with same `idempotencyKey` and **Check Status** via `get_pickup_attempt_status`).
  - `RecoverableError` (typed error message for `TokenExpired`, `TokenRevoked`, `WrongDelivery`, `WrongOperationCustomerQr`, `RateLimited`, etc. + **Scan Again** button).
  - `Confirmed` (brief confirmation banner → returns to active delivery in `EN_ROUTE_TO_DROPOFF`).
  - `FallbackAction` (only rendered if owner approves `OD-05` OTP or `OD-06` support escalation).
- **ViewModel Events:** `onQrScanned(rawPayload)`, `onRetryLastAttempt()`, `onCheckAttemptStatus()`, `onResumeScanning()`, `onToggleTorch()`, `onCameraUnavailable()`, `onBack()`.
- **Lifecycle & Cancellation:**
  - Pause `ImageAnalysis` immediately when a scan is submitted or lifecycle drops below `RESUMED`.
  - Cancel in-flight coroutine cleanly on `onCleared()`; **rethrow `CancellationException`** in gateway/ViewModel.
  - Reuse `CameraQrPreview` cooldown (2.5s) and clear raw token reference immediately after RPC returns.
  - Enforce `BackHandler` to return cleanly to `HOME` / `DELIVERIES` without altering `ARRIVED_AT_PICKUP`.

### 2.4 UI Entry Point Changes (When Approved)
- `RiderHomeScreen.kt` & `RiderDeliveriesScreen.kt`: when `delivery.stage == DeliveryStage.ARRIVED_AT_PICKUP`, replace the tap-only `advance_stage_btn` with a **Verify Pickup** button (`Icons.Filled.QrCodeScanner`) navigating to `RiderRoutes.PICKUP_VERIFICATION`.
- `RiderViewModel.advanceToNextStage()` & `advanceDeliveryStage()`: block `EN_ROUTE_TO_DROPOFF` locally with a typed guardrail error (mirroring the existing `DELIVERED` block) — **only** after coordinated cutover with backend `OD-04`.
- **Demo Mode (`DemoModeController`):** Provide a clearly labeled **non-production** local pickup QR simulator strictly inside Demo Mode (never usable in production).

### 2.5 Accessibility & Localization (EN / FR / AR + RTL)
- Dedicated `PickupVerificationStrings.kt` exposed via `Theme.kt` (`LocalPickupVerificationStrings`).
- All interactive controls (`Back`, `Torch`, `Open Settings`, `Scan Again`, `Retry`) enforce `>= 48.dp` touch targets.
- Use `Icons.AutoMirrored.Filled.ArrowBack` for directional back navigation.
- Meaningful TalkBack labels (`contentDescription`) on viewfinder state, torch state, error banners, and confirmation status (e.g., `liveRegion = LiveRegionMode.Polite` on error/confirmation messages).
- Verify Arabic RTL layout mirroring (`testTag`s in `snake_case`: `pickup_verify_btn`, `pickup_scanner_screen`, `pickup_torch_btn`, `pickup_retry_btn`, `pickup_error_banner`).

---

## 3. Merchant Web/PWA Integration Design (`EXT-04` — Planned)

Since Merchant is planned as a **Web/PWA application** (not Android), integration must respect browser constraints:

1. **Order Ready Trigger & Issuance:** When authorized merchant staff clicks **Order Ready**, the Web/PWA calls `issue_pickup_qr(p_order_id)`.
2. **Secure Token Handling:**
   - Response served with `Cache-Control: no-store`.
   - Hold QR payload string **in JS memory only** — NEVER write to `localStorage`, `sessionStorage`, `IndexedDB`, Service Worker cache, or URL query history.
   - Render QR client-side (SVG/Canvas) using high error correction (Level M or Q), quiet zone, crisp black-on-white contrast even in dark theme, and screen wake-lock (`navigator.wakeLock`) when supported.
3. **Expiration Display & Regeneration:**
   - Show server-adjusted countdown computed from `(expiresAtMillis - serverNowMillis)`.
   - Auto-hide expired QR and display **Generate New QR** button (invoking `issue_pickup_qr` which revokes the old token server-side and respects rate limits).
   - Provide explicit **Regenerate / Revoke** control if staff suspects a screenshot leak or repacks the order.
4. **Pickup Confirmation Status:**
   - Subscribe via Supabase Realtime (or polling fallback) to the order/delivery status.
   - On transition to `EN_ROUTE_TO_DROPOFF` / `PICKED_UP`, immediately clear QR payload from memory, hide the QR canvas, and show confirmed badge + Rider first name/timestamp (if approved by privacy policy).
5. **Merchant Permissions & Auth:**
   - Enforce RBAC server-side: only authenticated merchant staff belonging to `order.merchant_id` (and branch, if multi-branch) may mark `READY`, issue, or revoke pickup QRs.
   - Hide QR display automatically on sign-out, session expiration, or order cancellation.

---

## 4. Planned Test Coverage (For Future Implementation Phase)

| Layer | Key Test Cases |
|---|---|
| **Domain Parser** | Valid pickup URI/JSON; rejects plain order IDs, short/predictable tokens, oversized payloads, wrong version, and **Customer `DEC-10` QR payloads** (`WrongOperationCustomerQr`). |
| **Gateway DTO / Errors** | Maps every proposed RPC error code cleanly; rethrows `CancellationException`; never logs raw tokens. |
| **ViewModel** | Stable `idempotencyKey` preserved across retries & rotation; double-scan ignored while submitting; clears token from state after response; handles `PickupAlreadyCompleted` by reconciling active delivery. |
| **Repository / Dispatch** | `EN_ROUTE_TO_DROPOFF` blocked via ordinary tap; updates Room `rider_deliveries` only after server `Confirmed`; Demo Mode stays completely isolated from production RPCs. |
| **Compose UI (Robolectric)** | Camera permission denied / permanently denied / granted states; scanning/submitting/error/offline-retry/confirmed states; `>= 48.dp` touch targets; EN/FR/AR strings & Arabic RTL layout. |
| **Backend Integration (External)** | All security matrix tests listed in `PICKUP-QR-SECURITY-THREAT-MODEL.md` Section 4 (single-use race, wrong Rider, wrong Merchant, wrong scope, expired w/ skewed clock, revoked after reassignment). |
