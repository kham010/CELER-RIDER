# Awideg Rider — Phase R4.0: API Contract Draft (`/v1`)

> **Document Status:** Phase R4.0 Provisional Contract Draft — **NOT FROZEN** *(Reconciled in R4.1.8)*  
> **Warning:** Every endpoint, payload field, and event marked **`PROVISIONAL`** depends on cross-application reconciliation with Awideg Customer, Merchant, and Admin (`[EXTERNAL APPLICATION DEPENDENCY]`) and resolution of open decisions in `r4-open-decisions.md`.  
> **Baseline Fact:** `[VERIFIED CURRENT IMPLEMENTATION — R3.7 + R4.1.7]` Zero `/v1` network endpoints exist in Rider today; `UnwiredBackendVerificationGateway` returns `NetworkError`, and `LocalOfferDataSource` is initialized empty.

---

## 1. API Conventions, Headers & Identifiers `[PROPOSED DESIGN]`

- **Base Path:** `/v1/rider/...` over **HTTPS only** (`[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]`).
- **Required Canonical Identifiers:**
  - `riderId` (derived strictly from verified JWT `sub` / rider binding—**never trusted from request body**).
  - `customerId`, `merchantId`, `orderId`, `deliveryId`, `offerId`, `verificationId` (all server-generated UUIDs).
  - `orderNumber` (human-facing order display reference, e.g., `AWD-1042`).
- **Standard Request Headers:**
  - `Authorization: Bearer <jwt_access_token>` (required on all endpoints except auth login/refresh).
  - `Accept-Language: fr | en | ar` (mirrors Rider `AppLanguage` for localized user-facing server messages).
  - `Idempotency-Key: <uuid_v4>` (required on all mutating state/verification/escalation `POST` endpoints).
  - `X-Client-Platform: android-rider` / `X-App-Version: <versionCode>`.
- **Monetary Rule:** Every currency field MUST be an integer in centimes (`BIGINT` / JSON integer, `1 MAD = 100 centimes`, currency `"MAD"`). Never float/double.

---

## 2. Standard Error Envelope (`PROVISIONAL`) `[PROPOSED DESIGN]`

```json
{
  "error": {
    "code": "OFFER_EXPIRED",
    "message": "This delivery offer has expired.",
    "retryable": false,
    "serverTimestampMillis": 1766044800000,
    "details": {}
  }
}
```

| HTTP Status | Meaning | Example Error Codes |
|---|---|---|
| `400` | Validation / malformed request | `INVALID_PAYLOAD`, `INVALID_INPUT_FORMAT` |
| `401` | Missing, expired, or revoked JWT | `TOKEN_EXPIRED`, `SESSION_REVOKED` |
| `403` | Rider not approved, suspended, or does not own resource | `RIDER_NOT_ACTIVE`, `RIDER_SUSPENDED`, `FORBIDDEN_DELIVERY_OWNER`, `COD_CAP_EXCEEDED` |
| `404` | Resource missing | `OFFER_NOT_FOUND`, `DELIVERY_NOT_FOUND`, `VERIFICATION_ATTEMPT_NOT_FOUND` |
| `409` | Concurrency / state machine / idempotency mismatch | `OFFER_EXPIRED`, `OFFER_ALREADY_CLAIMED`, `ACTIVE_DELIVERY_EXISTS`, `INVALID_STAGE_TRANSITION`, `ORDER_NOT_READY_FOR_PICKUP`, `DELIVERY_CANCELLED`, `DELIVERY_REASSIGNED`, `IDEMPOTENCY_CONFLICT`, `ALREADY_VERIFIED`, `SERVER_CONFLICT` |
| `422` | Business rejection of proof | `INVALID_QR_TOKEN`, `WRONG_OPERATION_QR`, `EXPIRED_CODE`, `ALREADY_USED`, `WRONG_ORDER`, `INVALID_OTP`, `OTP_EXPIRED`, `OTP_ATTEMPTS_EXCEEDED`, `COD_AMOUNT_REQUIRED` |
| `426` | App update required | `MIN_APP_VERSION_REQUIRED` |
| `429` | Rate limit exceeded | `RATE_LIMITED` |
| `500` / `503` | Server error / transient outage (`retryable: true`) | `INTERNAL_ERROR`, `SERVICE_UNAVAILABLE` |

---

## 3. Endpoint Groups (`PROVISIONAL`) `[PROPOSED DESIGN]`

### Group A: Authentication, Registration & Rider Profile (`PROVISIONAL`)
*Aligned with `DEC-01` & `DEC-02` (`APPROVED — INITIAL LAUNCH`); exact DTO schemas remain `PROVISIONAL` pending backend freeze, SMS provider choice (out of R4.x discovery scope), Admin Web alignment (`EXT-05`), and open legal/CNDP validations. Note: `DEC-01` SMS login OTP is **completely separate** from `DEC-11` in-app customer delivery fallback OTP.*

- `POST /v1/rider/auth/otp/request` — Applicant enters mobile phone number; backend rate-limits and triggers one-time SMS OTP delivery (provider-agnostic). **Public (rate-limited).**
- `POST /v1/rider/auth/session` — Applicant verifies mobile phone number + SMS OTP (`DEC-01`). Returns short-lived access JWT (`role = rider`, strictly separated from Customer authorization), refresh token, verified phone status, registration state (`DRAFT | SUBMITTED | PENDING_REVIEW | APPROVED | REJECTED`), and operational status (`ACTIVE | SUSPENDED | DISABLED`). **Public (rate-limited).**
  - **Access Rule:** OTP verification succeeds for applicants without granting operational access; non-`ACTIVE` accounts are strictly rejected (`403 RIDER_NOT_ACTIVE`) on operational endpoints (`/availability`, `/telemetry`, `/offers/*`, `/deliveries/*`).
- `POST /v1/rider/auth/refresh` — Rotate refresh token; preserves separate `role = rider` authorization and rejects `SUSPENDED` / `DISABLED` riders (`403`) on operational token scopes.
- `DELETE /v1/rider/auth/session` — Revoke current device session + unregister FCM device token (**Auth: Verified Rider/Applicant**).
- `GET /v1/rider/registration` — Returns applicant's current registration application (`DRAFT | SUBMITTED | PENDING_REVIEW | APPROVED | REJECTED`), submitted fields/document checklist status, and recorded `rejectionReason` if `REJECTED` (**Auth: Phone-Verified Applicant**).
- `PUT /v1/rider/registration` & `POST /v1/rider/registration/submit` — Save `DRAFT` registration details (full legal name, DOB >= 18, verified phone, residential address & city, transportation method, profile photo, CIN/passport, plus applicable conditional docs) and submit/resubmit (`DRAFT -> SUBMITTED -> PENDING_REVIEW` or `REJECTED -> SUBMITTED` correction resubmission). Submission **never** auto-activates the account (**Auth: Phone-Verified Applicant**).
- `GET /v1/rider/me` — Returns authoritative `riderId`, `registrationStatus`, `accountStatus` (`ACTIVE | SUSPENDED | DISABLED`), `availability`, verified name/phone, transportation method, and dispatch eligibility flags (**Auth: Phone-Verified Rider**).
- `PATCH /v1/rider/me/profile` — Update mutable contact/preferred language fields (`language` `fr|en|ar`) (**Auth: Rider**; identity/legal/KYC changes are governed by `DEC-04` and Admin approval).
- `PUT /v1/rider/me/push-token` — Register/refresh FCM registration token + device install ID (**Auth: Rider**).

### Group B: Availability, Heartbeat & Location Telemetry (`PROVISIONAL`)
- `PUT /v1/rider/me/availability` — Request `{ "availability": "ONLINE_IDLE" | "OFFLINE", "location"?: { lat, lng, accuracyM, recordedAtMillis } }`.
  - **Server Checks:** Requires `accountStatus == ACTIVE`; rejects `OFFLINE` with `409 ACTIVE_DELIVERY_EXISTS` if Rider holds a non-terminal delivery; rejects `ONLINE_IDLE` with `403 RIDER_NOT_ACTIVE`, `403/409 COD_CAP_EXCEEDED` (`DEC-16`), or `409 LOCATION_REQUIRED` if no fresh fix exists.
- `POST /v1/rider/telemetry/location` — Batched GPS points `[{ lat, lng, accuracyM, speedMps?, headingDeg?, recordedAtMillis, activeDeliveryId? }]`.
  - **Auth:** Rider (`ACTIVE`). Updates rider's latest dispatch coordinates and, when `activeDeliveryId` is owned by rider, projects sanitized tracking state for Customer (`[EXTERNAL APPLICATION DEPENDENCY]`).

### Group C: Dispatch & Offers (`PROVISIONAL — NOT FROZEN`)
*Aligned with `DEC-09` (`APPROVED — INITIAL LAUNCH`): each Rider may have at most one active delivery at any given time; multi-order batching is explicitly deferred beyond initial launch. Keep assignment, delivery, and route concepts logically separable in final DTO/service design without implementing batching. Exact endpoint names and DTO schemas remain **`OPEN`** until implementation-design review.*

- `GET /v1/rider/offers/current` — Polling/reconnect recovery endpoint returning current `PENDING` unexpired `DeliveryOffer?` assigned to the authenticated rider (plus `serverTimestampMillis` for clock-skew adjustment).
- `POST /v1/rider/offers/{offerId}/accept` *(Requires `Idempotency-Key`)*:
  - **Auth:** Rider (`ACTIVE`, `ONLINE_IDLE`, zero active deliveries per `DEC-09`).
  - **Server Behavior:** Atomic transaction validates offer ownership & TTL, enforces database/transaction-level single-active-delivery exclusivity (preventing concurrent assignment races and duplicate active assignments), marks offer `ACCEPTED`, creates the active delivery bound to the assigned Rider with **server-generated `deliveryId`**, returns full `ActiveDelivery` parity (`deliveryId`, `offerId`, `orderId`, `orderNumber`, `stage`, `pickupLocation`, `dropoffLocation`, `pickupEtaMinutes`, `estimatedTripMinutes`, `distanceKm`, `paymentType`, `expectedCodCentimes`, `baseDeliveryFeeCentimes`, `tipCentimes`, `itemCount`, `itemSummary`, `deliveryNotes`, `acceptedAtMillis`, `serverTimestampMillis` — `[PROVISIONAL]`), and records an auditable assignment/acceptance event.
  - **Idempotency & Conflicts:** Repeating the same `Idempotency-Key` returns the original accepted delivery without creating a second active assignment; concurrent, expired, or conflicting requests (when an active delivery already exists) are rejected (`409`).
- `POST /v1/rider/offers/{offerId}/decline` *(Requires `Idempotency-Key`)* — Body: `{ "reason"?: "..." }`. Marks offer `DECLINED`, triggers backend reassignment to next candidate.

### Group D: Active Delivery Lifecycle & Sync (`PROVISIONAL — NOT FROZEN`)
- `GET /v1/rider/deliveries/active` — Authoritative active delivery state (server state is authoritative; local Room state is only a synchronized projection). A delivery remains active from Backend assignment/acceptance through restaurant pickup (`DEC-06` QR pickup confirmation), transit, and customer dropoff until authoritative server-side completion (`DEC-10` tech contract `OPEN`), or separately authorized Backend cancellation/reassignment/exceptional termination. Local UI or offline actions never release the active-delivery restriction.
- `POST /v1/rider/deliveries/{deliveryId}/stage` *(Requires `Idempotency-Key`)*:
  - **Body (`PROVISIONAL — NOT FROZEN`):** `{ "targetStage": "ARRIVED_AT_PICKUP" | "EN_ROUTE_TO_DROPOFF" | "ARRIVED_AT_DROPOFF", "clientTimestampMillis": ..., "location"?: {...}, ... }`. *(For `EN_ROUTE_TO_DROPOFF`, `DEC-06` **rejects** Rider-only tap and requires submitting the Merchant-displayed, Backend-issued pickup QR credential—either via this endpoint or a dedicated provisional pickup-verification endpoint; exact field/endpoint shape, QR token format, and TTL/renewal rules remain **`OPEN`**.)*
  - **Rules:** Rider **cannot** transition to `DELIVERED` via this endpoint (returns `403/409 VERIFICATION_REQUIRED`). `EN_ROUTE_TO_DROPOFF` **strictly requires** server-side pickup QR validation (`order.status == READY`, assigned Rider ownership, expected Merchant, valid/unexpired/unused pickup-scoped QR credential, idempotent retry handling, and atomic credential consumption; Rider must **not** advance stage locally before Backend confirmation). `pickupPin` is deprecated from candidate options per `DEC-06`. Cancellation or exceptional resolution must follow separately authorized Backend workflows and never automatically release the Rider without authoritative confirmation.
- `GET /v1/rider/deliveries/history?cursor=...&limit=...` — Paginated `DELIVERED` and `CANCELLED` deliveries synced from backend (`[PROPOSED DESIGN]`).

### Group E: Delivery Verification & Exceptional Escalation (`PROVISIONAL — NOT FROZEN`)
*Note: Reconciles Rider's existing `DeliveryVerificationGateway` while fixing the offline `PENDING_SERVER_ACK` & COD-reporting gaps verified in R4.0. Aligned with **`DEC-10`** (`CUSTOMER DELIVERY QR CONCEPT APPROVED — TECHNICAL CONTRACT PARTIALLY APPROVED`), **`DEC-11`** (`APPROVED — INITIAL LAUNCH` business decision: in-app Customer delivery OTP fallback, no SMS, strictly separate from `DEC-01` & `DEC-06`), and **`DEC-12`** (`APPROVED — INITIAL LAUNCH` policy: online verification mandatory; offline failure recorded locally as exceptional/pending event, never `DELIVERED`, Rider stays active-locked per `DEC-09`, syncs on reconnect without auto-completion/auto-release, only authorized Backend resolution finalizes outcome & releases Rider). Exact endpoint paths, DTO schemas, QR token encoding/hashing, shared URI/JSON payload format, `DEC-11` OTP parameters, and `DEC-12` technical/operational details (reason codes, required evidence, retry/sync schedule, Admin/escalation workflow, approvers, timeout policy, retention/privacy) remain **`OPEN`**.*

- `POST /v1/rider/deliveries/{deliveryId}/verify` *(Requires `Idempotency-Key`)*:
  - **Body (`PROVISIONAL — NOT FROZEN`):**
    - `method`: `"QR"` | `"OTP"` (`QR` primary per `DEC-10`; `OTP` in-app fallback per `DEC-11`)
    - `qrToken`: `String?` (required when `method == "QR"`)
    - `otpCode`: `String?` (required when `method == "OTP"`)
    - `reportedCashCollectedCentimes`: `Long?` (required when `paymentType == CASH_ON_DELIVERY` `[PROPOSED DESIGN]`)
    - `cashDiscrepancyReason`: `String?`
    - `clientTimestampMillis`: `Long`
  - **Security, Binding & Reassignment Rules (`DEC-10` Partially Approved; `DEC-11` Business Decision Approved / Proposed Security Rules):**
    - Validates delivery is eligible for delivery verification (current delivery state & credential validity), `order` binding (not relying on mutable `deliveryId`), `delivery.rider_id == auth.rider_id` (currently assigned Rider), credential matches the `DELIVERY` operation (never `DEC-06` pickup and never `DEC-01` auth OTP), single-use consumption, replay/cross-order protection, and auditable server logging.
    - **QR (`DEC-10`):** >=128-bit unpredictable token (stored as secure hash/protected representation server-side where practical, free of PII), expiration & controlled renewal (never multiple simultaneously valid credentials), and **reassignment invalidation** (any Rider reassignment invalidates all prior unconsumed delivery QR credentials for that order independently of expiration time; previous Rider cannot complete delivery with an old credential).
    - **In-App OTP Fallback (`DEC-11`):** Displayed inside the Customer app (never via SMS) when QR verification cannot be used; unpredictable server-side generation, single-use, bound to order + `DELIVERY` operation + currently assigned Rider, invalidated on successful use. Exact OTP length/format, TTL, max attempts/lockout, regeneration/invalidation rules, and QR+OTP coexistence vs. replacement remain **`OPEN`**.
    - **No Local/Offline Completion:** Offline delivery completion is prohibited for initial launch under both `DEC-10` and `DEC-11`; a failed network request MUST NOT consume the QR or OTP credential or mark `DELIVERED`.
    - **If client failed before reaching server, client MAY safely retry this exact `POST` with the same `Idempotency-Key` and proof payload.**
    - **Response (`200 OK`):** `{ "status": "VERIFIED", "verificationId": "...", "serverConfirmationId": "...", "confirmedAtMillis": ..., "codCollectionStatus": "..." }` (atomically consumes credential, records auditable server timestamp/outcome, transitions authoritative state to `DELIVERED`, and exposes authoritative result to Rider and Customer).
    - **Response (`202 Accepted`):** `{ "status": "PENDING_ON_SERVER", "verificationId": "..." }` (only if async processing needed).
    - **Conflict (`409`):** If an exceptional escalation already exists and Admin has not closed it, server records conflict or resolves per policy (`SERVER_CONFLICT_PENDING_RESOLUTION`).
- `GET /v1/rider/deliveries/{deliveryId}/verifications/{idempotencyKey}` — Status lookup **only** for ambiguous `202`/read-timeout recovery where the server already received the `Idempotency-Key`. Returns `404 VERIFICATION_ATTEMPT_NOT_FOUND` if the attempt never reached the server (distinct from `404 DELIVERY_NOT_FOUND`) so the client can safely unlock retry/method switch (`[PROVISIONAL]`).
- `POST /v1/rider/deliveries/{deliveryId}/exceptional` *(Requires `Idempotency-Key`; `PROVISIONAL — NOT FROZEN`)*:
  - **Provisional Draft Body (Categories/Evidence/DTOs `OPEN` per `DEC-12`/`DEC-13`):** `{ "reason": "...", "note"?: "...", "reportedCashCollectedCentimes"?: Long, "reportedAtMillis": Long, "location"?: {...} }` *(R4.1.7 local enum `ExceptionalDeliveryReason` currently has 6 entries: `CUSTOMER_UNREACHABLE`, `QR_AND_OTP_UNAVAILABLE`, `CAMERA_OR_DEVICE_ISSUE`, `CUSTOMER_REFUSED_OR_DISPUTE`, `CONNECTIVITY_UNAVAILABLE`, `OTHER`; authoritative server categories, required evidence/photo/GPS/note rules, and duplicate-prevention contract remain **`OPEN`**)*.
  - **Response (`201/200` — `PROVISIONAL`):** `{ "supportCaseId": "...", "status": "OPEN_PENDING_REVIEW", "recordedAtMillis": ... }` (maps to `ExceptionalOutboxSyncStatus.SYNCED` = **State 3: Backend Ingestion Acknowledgment ONLY**).
  - **Mandatory `DEC-12` 5-State Rules:** (1) Local State (`PENDING_SYNC`) and (2) Pending Sync keep the delivery active and `DEC-09`-locked; (3) Ingestion Acknowledgment (`SYNCED` + `supportCaseId`) **NEVER** marks `DELIVERED`, **NEVER** treats local evidence as independent proof, and **NEVER** automatically releases the Rider; only (4) Authoritative Backend Resolution pushed/synced as (5) Final Delivery Completion/Closure (`DELIVERED`, `CANCELLED`, or authorized release) completes the order and frees the Rider. Must enforce idempotency and auditability across retries.

### Group F: Earnings, COD Ledger & Payouts (`PROVISIONAL`)
- `GET /v1/rider/earnings/summary?period=...` — Authoritative server breakdown (`today`, `thisWeek`, `allTime` in centimes, plus adjustments and unsettled COD balance).
- `GET /v1/rider/cod/ledger?cursor=...` — COD delivery obligations, reported vs. platform-confirmed amounts, disputes, and cash handover settlements.
- `GET /v1/rider/payouts?cursor=...` — Payout batches, settlement dates, net amounts in centimes, and status (`PENDING`, `PROCESSING`, `PAID`, `FAILED`).

### Group G: Notifications & Support (`PROVISIONAL`)
- `GET /v1/rider/notifications?cursor=...` — Server-authored inbox items (`OFFER`, `ORDER_CANCELLED`, `EXCEPTIONAL_RESOLVED`, `PAYOUT`, `SYSTEM`) replacing `SharedNotificationFixtures`.
- `POST /v1/rider/notifications/{id}/read`, `DELETE /v1/rider/notifications/{id}` (`[PROVISIONAL — GAP-02]`), and `DELETE /v1/rider/notifications` — Sync read/delete/clear state.
- `GET /v1/rider/support/contact` — Active operations support phone/channels (`[UNRESOLVED BUSINESS DECISION]`).

---

## 4. External Cross-App Contracts Needed (Not Owned by Rider) `[EXTERNAL APPLICATION DEPENDENCY]`

| Consumer / Producer | Dependency Needed by Rider Contract (`OPEN` / Unverified in External Repos) |
|---|---|
| **Customer Android** | (`DEC-10` **partially approved**, `DEC-11` **in-app fallback business decision approved**; **shared formats & Customer repo `OPEN` / unverified**) Must request/retrieve a Backend-issued, unpredictable (>=128-bit entropy, PII-free), order-bound, single-use **delivery QR** at the appropriate delivery stage, display it, support Backend-controlled renewal (without keeping multiple valid credentials or surviving Rider reassignment), keep restaurant/pickup QRs strictly separate, and display the Backend-issued **in-app fallback delivery OTP** (`DEC-11` — no SMS, separate from `DEC-01` auth OTP) when QR verification cannot be used. Rider's `DeliveryQrPayloadParser` supports URI/JSON and `DeliveryOtpValidator` checks `4..8` alphanumeric, whereas Customer's actual QR/OTP UI & generator are unavailable here; **exact shared QR payload format, token encoding/hashing, QR TTL, and OTP format/TTL/attempts/regeneration/coexistence remain `OPEN`**. |
| **Merchant Web/PWA** | (`DEC-06` `APPROVED — INITIAL LAUNCH`; **Merchant implementation `OPEN` / unverified**) Must receive/reflect authoritative readiness states (`READY`), display the **Backend-issued pickup QR** in the Merchant app, handle pickup QR expiration/renewal per final contract, reflect pickup completion after Backend confirmation, and trigger cancellation events if restaurant rejects/cancels. |
| **Rider Android** | (`DEC-06` & two-party QR flow; **not yet implemented in R3.7**) Must scan the Merchant's pickup QR at the restaurant, submit the credential to the Backend, never advance to `EN_ROUTE_TO_DROPOFF` before Backend confirmation, and separately scan the Customer delivery QR at dropoff. |
| **Admin Web** | (`EXT-05`/`EXT-06`/`EXT-07` — `OPEN` / unverified) Approves/suspends riders; executes escalation & Admin intervention workflow for `DEC-12` pending exceptional cases (`OPEN`: resolution outcomes, approvers, timeout/prolonged-delivery rules, customer dispute handling); resolves `SERVER_CONFLICT_PENDING_RESOLUTION`; audits verification attempts; confirms COD cash handovers and triggers payouts. |
