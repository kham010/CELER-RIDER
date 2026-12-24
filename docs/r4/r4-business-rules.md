# Awideg Rider — Phase R4.0: Business Rules Specification

> **Document Status:** Phase R4.0 Read-Only Discovery  
> **Monetary Convention:** All currency amounts MUST use integer minor units (**centimes**, `1 MAD = 100 centimes`, `Long` in Kotlin, `BIGINT` in PostgreSQL). Floating-point (`Double`/`Float`/`REAL`) money representation is strictly prohibited (`[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` & `[VERIFIED CURRENT IMPLEMENTATION]` in Rider v4).  
> **Legal / Tax / Liability Disclaimer:** No Moroccan tax rates, labor classifications, cash liability percentages, or statutory payout rules are invented here. Items requiring Moroccan legal, accounting, or tax sign-off are explicitly flagged.

---

## 1. Rider Identity, Onboarding & Account State Rules

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION]` `PreferencesManager` stores local `fullName`, `email`, and `phone` (`awideg_prefs`), explicitly documented as non-authoritative display metadata. There is no login, `riderId`, password/OTP auth, or account status check.

### Approved Authentication Rules (`DEC-01` — `APPROVED — INITIAL LAUNCH`)
- **Phone + SMS OTP Authentication:**
  - Rider authentication uses a **mobile phone number** verified via a **one-time SMS OTP** (specific SMS provider not selected in R4.x discovery).
  - The mobile phone number MUST be verified via OTP before the applicant can proceed with account activation.
  - **Auth != Operational Authorization:** Successful OTP login verifies phone possession only; it does **NOT** automatically grant operational Rider access.
  - **Role Separation:** Customer and Rider roles MUST remain **separately authorized** (distinct JWT role/audience authorization), even when one person holds multiple Awideg platform roles.
- **Expected Authentication Flow:**
  1. Applicant enters their mobile phone number.
  2. System sends a one-time SMS OTP.
  3. Applicant verifies the SMS OTP.
  4. System checks the applicant's registration application and approval status.
  5. Applicants in `DRAFT`, `SUBMITTED`, `PENDING_REVIEW`, `APPROVED` (not yet activated), `REJECTED`, `SUSPENDED`, or `DISABLED` states **cannot** access operational Rider features or receive delivery offers.
  6. Only `ACTIVE`, Admin-approved Riders receive operational Rider access.

### Approved Open Registration & Document Verification Rules (`DEC-02` — `APPROVED — INITIAL LAUNCH`)
- **Open Applicant-Initiated Model:** Awideg uses an open, applicant-initiated registration model inspired by Glovo's driver onboarding approach. Applicants submit their own registration applications; Awideg Admin reviews applications and supporting documents before approving or rejecting them.
- **Required Applicant Information:**
  - Full legal name
  - Date of birth (minimum age: **18**)
  - Mobile phone number (OTP-verified)
  - Residential address and city
  - Preferred transportation method
  - Profile photograph
- **Identity Document:**
  - Moroccan National Identity Card (**CIN**), or **passport**.
- **Conditional Documents (NOT universally mandatory):**
  - Valid driving licence, **when required** for the selected transportation method
  - Vehicle registration documents, **when applicable**
  - Vehicle insurance documents, **when applicable**
  - Criminal record certificate, **if required** by applicable onboarding policy and legal review
  - Self-employed status or other professional registration documents, **when applicable**
  - Bank account details (**RIB**), **when required** for Rider payouts
- **Registration & Activation Lifecycle:**
  - Registration lifecycle: `DRAFT -> SUBMITTED -> PENDING_REVIEW -> APPROVED / REJECTED`
  - Activation transition (after approval and completion of all required activation conditions): `APPROVED -> ACTIVE`
  - Post-activation operational restrictions: `SUSPENDED` / `DISABLED` (handled by Admin; suspension rules for in-flight deliveries remain `[UNRESOLVED BUSINESS DECISION]` under `DEC-03`).
- **Governance, Audit & Resubmission Rules:**
  - Submitting an application (`SUBMITTED` / `PENDING_REVIEW`) **never** automatically activates a Rider account.
  - Admin MUST review the application and supporting documents and explicitly **approve** or **reject** it (`[EXTERNAL APPLICATION DEPENDENCY]` — Admin Web).
  - Every `REJECTED` decision MUST include a recorded rejection reason.
  - **Resubmission / Correction Process:** A rejected applicant (unless permanently barred/disabled) may review the recorded rejection reason, correct applicant fields or re-upload rejected/missing documents (`REJECTED -> DRAFT -> SUBMITTED` or direct correction resubmission), and re-enter `PENDING_REVIEW` for fresh Admin review.
  - **Only `ACTIVE` Riders** can receive delivery offers or execute deliveries.
  - All document views, verification decisions, approvals, and rejections MUST be logged in an immutable audit trail (`audit_events`).
  - Access to identity and sensitive onboarding documents MUST be strictly restricted to authorized personnel.

### Remaining Legal, Privacy & Regulatory Safeguards (OPEN — Mandatory Before Production Launch)
> **Notice:** The approved initial-launch document list above is a **product requirement**, NOT a legal certification. Do not assume every listed document is required by Glovo or by Moroccan law. The following items remain **OPEN** and require formal legal/regulatory validation before production launch:
- Moroccan legal requirements for delivery workers and independent-contractor vs. employment classification.
- Minimum age and statutory right-to-work requirements in Morocco.
- Which identity, vehicle, professional, and criminal-record documents may legally be collected and processed.
- **CNDP** (Commission Nationale de contrôle de la protection des Données à caractère Personnel) and applicable personal-data protection compliance.
- Document retention and deletion periods.
- Secure storage, access control, and encryption-at-rest requirements for sensitive documents.
- Suspension behavior when an active Rider has an in-flight delivery (`DEC-03`).

---

## 2. Availability, Presence & Dispatch Rules

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION]` `RiderAvailability` = `OFFLINE`, `ONLINE_IDLE`, `ON_DELIVERY`. Stored locally in DataStore (`rider_availability`) and combined with `riderDeliveryDao.observeActiveDelivery()`. Going `OFFLINE` is blocked locally if an active delivery exists (`AvailabilityChangeResult.ActiveDeliveryInProgress`).
- `[VERIFIED CURRENT IMPLEMENTATION]` `LocalOfferDataSource` holds at most one in-memory `DeliveryOffer?`, `OfferExpirationEvaluator` checks `expiresAtMillis` against device clock, and `LocalRiderDispatchRepository.acceptOffer` checks `countActiveDeliveries() == 0`.

### Target Rules
- `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` **Dispatch Strategy:** Automatic assignment offer to the nearest eligible available rider.
- `[PROPOSED DESIGN]` **Server-Side Availability Authority:**
  - Client availability requests (`ONLINE_IDLE` / `OFFLINE`) are **requests to the backend**, not locally authoritative.
  - A rider is dispatch-eligible **only if ALL conditions hold** on the server:
    1. `rider.account_status == ACTIVE`.
    2. `rider.availability == ONLINE_IDLE` (not `OFFLINE`, not `ON_DELIVERY`, no non-terminal delivery assigned).
    3. **Fresh location heartbeat:** Latest valid GPS fix is younger than the freshness threshold (e.g., `<= 60–90s` `[UNRESOLVED BUSINESS DECISION]`) with acceptable accuracy (e.g., `<= 100m`).
    4. **No dispatch hold:** Rider is not exceeding COD cash-holding cap or under an unresolved operational hold (`[UNRESOLVED BUSINESS DECISION]`).
    5. **Zone/Vehicle match:** Within pickup dispatch radius and matching vehicle/capacity constraints (`[UNRESOLVED BUSINESS DECISION]`).
- `[PROPOSED DESIGN]` **Candidate Selection & Fallback:**
  - Rank eligible candidates by distance (or road ETA) to pickup restaurant, excluding riders who already declined/timed out on the same `offer_group` / `orderId`.
  - Send **exclusive short-lived offer** (`DeliveryOffer`, TTL e.g. 25–45 seconds `[UNRESOLVED BUSINESS DECISION]`) with a server-enforced `expiresAtEpochMillis`.
  - On decline, expiration, or heartbeat drop, backend transitions offer to `DECLINED`/`EXPIRED`, creates next `DeliveryOffer` for the next eligible candidate, and after N failed cycles escalates to Admin (`[EXTERNAL APPLICATION DEPENDENCY]`).
- **`[DEC-09 — APPROVED — INITIAL LAUNCH (R4.1.3)]` Single Active Delivery Rule & Deferred Batching:**
  - **Approved Scope:** Each Rider may have **at most ONE active delivery at any given time** (Option A). Multi-order batching is **explicitly deferred beyond the initial launch** (deferred scope, not an unresolved initial-launch approval).
  - **Exact Active-Delivery Definition:**
    1. An assigned delivery becomes active according to the authoritative Backend assignment/acceptance workflow.
    2. A Rider with an active delivery **cannot** accept or be assigned another delivery.
    3. The delivery remains active throughout **restaurant pickup** (consistent with QR-based pickup confirmation under **`DEC-06`**), **transit**, and **customer dropoff**.
    4. The delivery is considered complete **only after successful server-side customer delivery verification** (`DEC-10` concept & partial contract approved / shared format & TTL `OPEN`; `DEC-11` business decision approved / tech parameters `OPEN`; `DEC-12` policy approved / tech & operational details `OPEN`).
    5. Local UI changes or offline actions **must not** release the active-delivery restriction; local Room state is only a synchronized projection of authoritative server state.
    6. Cancellation and exceptional termination must follow **separately authorized Backend workflows**; cancellation must **not** be assumed to automatically release the Rider without authoritative Backend confirmation.
  - **Mandatory Backend Concurrency & Integrity Invariants** *(final DB schema, index definitions, locking mechanics, and API/DTO specs remain `OPEN` until implementation-design review)*:
    1. Enforce at most one active delivery per Rider at the **database/transaction level**.
    2. Prevent concurrent assignment races.
    3. Assignment and active-delivery reservation must be **atomic**.
    4. Duplicate requests must **not** create multiple active assignments.
    5. A delivery must remain bound to its **currently assigned Rider**.
    6. Reassignment must safely release the previous assignment and reserve the new one within an **authorized transaction**.
    7. Server state is **authoritative**; local Room state is only a synchronized projection.
    8. Preserve an **auditable history** of assignments, acceptance, reassignment, and completion.
  - **Future Batching Compatibility:** Do not implement batching or multi-stop route logic now, but avoid architectural assumptions that make future batching impossible by keeping **assignment**, **delivery**, and **route** concepts logically separable.
- `[PROPOSED DESIGN]` **Atomic Acceptance & Concurrency Safety (`PROVISIONAL — NOT FROZEN`):**
  - Offer acceptance (`POST /v1/rider/offers/{offerId}/accept`) MUST execute inside an atomic database transaction checking offer ownership, pending status, and expiration while reserving the Rider's single active-delivery slot under DB/transaction-level exclusivity (`DEC-09`).
  - Simultaneous, duplicate, or conflicting accept attempts must not create multiple active assignments (returning a conflict error when expired, claimed, or active delivery already exists).
  - Server generates authoritative `deliveryId` and binds the order, offer, and assigned Rider.
- `[PROPOSED DESIGN]` **Disconnection During Offer vs. Active Delivery:**
  - **During pending offer:** If rider disconnects and does not accept before server `expiresAt`, server expires the offer cleanly and reassigns. Client must discard stale offers using server expiry / server sync.
  - **During active delivery:** Rider **cannot** transition to `OFFLINE` or release the active-delivery restriction via local UI or offline actions. Temporary cellular drop does **not** unassign an active delivery; if connectivity drops for an extended threshold before pickup, Admin/dispatch policy determines reassignment (`[UNRESOLVED BUSINESS DECISION]`).

---

## 3. Delivery Lifecycle & State Transitions

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION]` `DeliveryStage`: `EN_ROUTE_TO_PICKUP -> ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF -> ARRIVED_AT_DROPOFF -> DELIVERED` (plus `CANCELLED`, which currently has no transition logic in `DeliveryLifecycleEngine.transition`).
- `[VERIFIED CURRENT IMPLEMENTATION]` Transition `ARRIVED_AT_DROPOFF -> DELIVERED` is blocked unless `delivery_verifications.status == VERIFIED`, `serverConfirmationId` is non-blank, and `exceptional_delivery_outbox` has no record.

### Target Authoritative State Machine `[PROPOSED DESIGN]`

| Transition | Triggering Actor | Server Preconditions | Authoritative Timestamp |
|---|---|---|---|
| `(Accepted) -> EN_ROUTE_TO_PICKUP` | Backend on `acceptOffer` | Offer `PENDING`, unexpired, rider `ONLINE_IDLE` | `accepted_at` (Server) |
| `EN_ROUTE_TO_PICKUP -> ARRIVED_AT_PICKUP` | Rider | Order not cancelled; optional pickup geofence advisory (`[UNRESOLVED BUSINESS DECISION]`) | `arrived_at_pickup_at` (Server) |
| `ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF` | **Backend ONLY** (triggered by Rider scanning Merchant pickup QR; Rider-only tap **REJECTED**) (`DEC-06` `APPROVED — INITIAL LAUNCH`) | Order belongs to expected Merchant and is `READY`; Rider is currently assigned Rider; pickup QR credential is valid, unexpired, unused, and bound to exact `(order, pickup)` operation; pickup not yet completed (`[EXTERNAL APPLICATION DEPENDENCY]` — `EXT-04`) | `picked_up_at` (Server) |
| `EN_ROUTE_TO_DROPOFF -> ARRIVED_AT_DROPOFF` | Rider | Order not cancelled; optional dropoff geofence advisory | `arrived_at_dropoff_at` (Server) |
| `ARRIVED_AT_DROPOFF -> DELIVERED` | **Backend ONLY** (via Verification or Admin resolution) | Valid QR/OTP verification OR Admin-approved exceptional completion | `completed_at` (Server) |
| `Any non-terminal -> CANCELLED` | Backend / Admin / Merchant / Customer (pre-pickup) | Cancellation policy & reason code recorded; rider slot freed | `cancelled_at` (Server) |
| `Any non-terminal -> REASSIGNED` (or `CANCELLED` for Rider A + new `deliveryId` for Rider B) | Backend / Admin | Old delivery record closed as `REASSIGNED` (or `CANCELLED` with reassignment reason); new `deliveryId` created for Rider B | `reassigned_at` (Server) |

- `[PROPOSED DESIGN]` **Terminal & Reassignment Rules:**
  - Rider app must treat authoritative server `DELIVERED`, `CANCELLED`, and `REASSIGNED` outcomes as **terminal** (`DEC-09`).
  - Cancellation and exceptional termination follow **separately authorized Backend workflows** (`DEC-09`, `DEC-12`); Rider local UI or offline actions must never assume cancellation or exceptional escalation automatically releases the active-delivery slot without authoritative Backend confirmation.
  - Under `DEC-12` (`APPROVED — INITIAL LAUNCH` policy), if an offline verification failure is recorded locally and/or synchronized to Backend as a pending exceptional event, the delivery remains active and reserved for the currently assigned Rider (blocking new delivery offers) until an **authorized Backend resolution** determines the final delivery outcome and releases the Rider.
  - On authoritative `CANCELLED` or `REASSIGNED` (or authorized exceptional resolution) pushed/synced from server (after the authorized transaction safely releases the previous assignment), Rider clears active delivery projection in Room, closes any local `PENDING_SERVER_ACK` verification UI, and returns rider to `ONLINE_IDLE` (unless suspended/offline).
  - Under `DEC-06` (`APPROVED — INITIAL LAUNCH`), `ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF` **requires server-side QR verification** and **cannot** occur offline or via a Rider-only button tap. Connectivity/offline buffering rules for `ARRIVED_AT_PICKUP` and `ARRIVED_AT_DROPOFF` remain `[UNRESOLVED BUSINESS DECISION]` (`DEC-07`).

---

## 4. Two-Party Pickup & Customer Delivery Verification Rules

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION — R3.7 + R4.1.7]` CameraX + ZXing scanner in `QrCodeScannerView.kt`; strict parser `DeliveryQrPayloadParser` (`awideg://delivery-verify?v=1&order=...&token=...` or `delivery_proof` JSON, opaque token `20..256` chars, `>= 8` distinct chars); `DeliveryOtpValidator` (`^[A-Za-z0-9]{4,8}$`); `delivery_verifications` + `exceptional_delivery_outbox`; `UnwiredBackendVerificationGateway` placeholder. In **R4.1.7**, local `DEC-12` safeguards were implemented: `ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE`, duplicate/QR-OTP bypass suppression when an outbox entry exists, `safeGatewayCall()` fail-closed handling, `RiderViewModel` initial-online + reconnect outbox sync, and active-lock / non-completion UI notices (`exceptionalActiveLockNotice`, `verification_record_offline_exception_btn`, `isAwaitingBackendResolution`). Still **NOT implemented**: restaurant pickup QR scanning (`LocalRiderDispatchRepository.advanceDeliveryStage` transitions `ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF` locally on tap, violating `DEC-06` if shipped as-is), `/v1` network endpoints, `WorkManager` background sync, and State 4/5 backend resolution sync.
- `[TECHNICAL RISK]` Two pre-existing bugs remain verified in `LocalDeliveryVerificationRepository.kt` & `DeliveryVerificationScreen.kt` (`RISK-01`):
  1. `PendingVerificationCheckRequest` omits `parsedToken`/`otpCode`, so if an attempt fails offline before reaching the server (`PENDING_SERVER_ACK`), polling `checkVerificationStatus` can never validate the proof, while `PendingAttemptConflict` blocks retries.
  2. UI `"Switch to OTP"` in `VerificationPendingCard` switches UI mode without cancelling `PENDING_SERVER_ACK`, guaranteeing `PendingAttemptConflict`.

### Cross-App Two-Operation Verification Model (`R4.1.2` / `R4.1.4` / `R4.1.5`)
Awideg uses **two distinct two-party verification operations** proving separate physical handovers:
- **Operation A — Restaurant Pickup (`DEC-06` — `APPROVED — INITIAL LAUNCH`):** Merchant displays a Backend-issued pickup QR (`READY` order) -> assigned Rider scans -> proves **Restaurant-to-Rider** handover (`ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`).
- **Operation B — Customer Delivery (`DEC-10` Primary QR Partially Approved; `DEC-11` In-App Fallback OTP Business Decision Approved, Tech Parameters `OPEN`):** Customer displays a Backend-issued delivery QR (primary) or, when QR verification cannot be used, an in-app fallback delivery OTP (no SMS) -> assigned Rider scans QR or enters OTP -> proves **Rider-to-Customer** handover (`ARRIVED_AT_DROPOFF -> DELIVERED`).
- **Strict Operation Isolation:** A restaurant pickup QR credential MUST NEVER validate a customer delivery, and a customer delivery QR or fallback OTP (`DEC-10`/`DEC-11`) MUST NEVER validate a restaurant pickup (`DEC-06`) or Rider login authentication (`DEC-01` SMS OTP). Restaurant storefront/menu sharing QRs MUST also be rejected.

### Operation A: Approved Restaurant Pickup QR Workflow & Mandatory Rules (`DEC-06` — `APPROVED — INITIAL LAUNCH`)
*The owner explicitly rejects a simple Rider-only button-tap pickup confirmation.*
1. Merchant prepares the order and marks it as `READY` (`[EXTERNAL APPLICATION DEPENDENCY]` — `EXT-04`).
2. Backend generates a secure, unpredictable, short-lived, single-use pickup QR credential bound specifically to that order and the pickup operation.
3. Merchant displays the pickup QR code in the Merchant application.
4. The assigned Rider arrives at the restaurant (`ARRIVED_AT_PICKUP`) and scans the displayed pickup QR using the Rider application.
5. Rider submits the scanned pickup credential to the Backend.
6. Backend validates all of the following before confirming pickup:
   - Authenticated Rider is the currently assigned Rider for that delivery.
   - Order belongs to the expected Merchant.
   - Order is in the `READY` state.
   - Scanned credential belongs to that exact order and the pickup operation.
   - Credential is valid, unexpired, and unused.
   - Pickup has not already been completed (handling idempotent retries safely).
7. Backend atomically records pickup confirmation, consumes the pickup QR credential, and transitions the delivery to `EN_ROUTE_TO_DROPOFF` (`picked_up_at`).
8. Rider application updates to `EN_ROUTE_TO_DROPOFF` and shows pickup confirmation **only after** authoritative Backend confirmation.
- **Mandatory Pickup Rules:**
  - Arrival at the restaurant (`ARRIVED_AT_PICKUP`) is **not** proof of pickup.
  - Pickup QR credentials are non-reusable (`single-use`) and server-authoritative for generation, verification, and consumption.
  - Retries on transient network failures MUST be idempotent without creating duplicate pickup events.
  - Pickup events MUST be auditable (order, Merchant, Rider, server timestamp).
  - QR payloads MUST NOT expose sensitive personal data (PII).
  - Unresolved technical details (exact pickup QR payload schema, expiration duration, renewal policy, Merchant fallback if tablet fails) remain **`OPEN`**.

### Operation B: Customer Delivery Verification Rules (`DEC-10` Partially Approved; `DEC-11` & `DEC-12` Policy Approved / Technical Parameters `OPEN`)
1. **Customer Delivery QR Flow — Primary Method (`DEC-10` Owner-Approved Rules):**
   - Customer application requests a delivery QR credential from the shared Backend; Backend generates it; Customer displays the Backend-issued QR; Rider scans it and submits it to Backend for verification.
   - Backend is **strictly authoritative** for validation, consumption, and delivery completion. Local Rider or Customer state **cannot** independently mark a delivery as `DELIVERED`.
   - **Credential Binding:** Customer delivery QR is bound to the **order** rather than relying on a mutable delivery ID, and Backend MUST additionally validate that the authenticated Rider is the **currently assigned Rider** for that order.
   - **Reassignment Invalidation Rule:** When the assigned Rider changes, **every previously issued, unconsumed delivery QR credential for that order MUST be invalidated** (independently of its expiration time); the newly assigned Rider must use a newly issued credential; the previous Rider must not be able to complete delivery with an old credential; invalidation/reassignment must be handled safely by Backend; and **old and new credentials must never remain simultaneously valid**.
   - **Proposed 11-Step Delivery Verification Workflow:**
     1. Rider reaches customer dropoff.
     2. Backend confirms the delivery is eligible for delivery verification.
     3. Customer requests or retrieves a valid delivery QR.
     4. Backend issues a credential bound to the order and current assignment.
     5. Customer displays the QR.
     6. Rider scans the QR.
     7. Rider submits the token with an idempotency key to Backend.
     8. Backend validates the order, token, expiration, single-use state, and authenticated Rider assignment.
     9. Backend atomically consumes the credential and records successful delivery.
     10. Backend changes the authoritative delivery/order state to `DELIVERED`.
     11. Both applications receive or retrieve the authoritative result. *(No local-only completion is allowed.)*
   - **Expiration & Renewal Requirements (Exact TTL Duration `OPEN`):** Expiration and controlled renewal are mandatory technical requirements. Expired credentials MUST be rejected; Customer must be able to request or obtain a renewed credential through Backend; renewal MUST NOT create multiple simultaneously valid credentials; renewal MUST respect the current Rider assignment; and reassignment invalidates previous credentials independently of their expiration time.
   - **Customer/Rider Compatibility & Remaining Open Details (`OPEN`):** Existing Rider parser (`DeliveryQrPayloadParser`) supports URI and flat JSON forms, whereas Customer's actual QR generator is not available in this repository (`EXT-02`). Exact shared payload format, final token encoding/hashing algorithms, and exact expiration TTL duration remain **`OPEN`** until technical review and external contract alignment.
2. **In-App Delivery OTP Fallback (`DEC-11` — Business Decision `APPROVED — INITIAL LAUNCH`; Technical Parameters `OPEN`):**
   - **Approved Business Workflow:**
     1. QR (`DEC-10`) remains the **primary** customer delivery verification method.
     2. If QR verification cannot be used, the Customer app may display a fallback delivery OTP **inside the Customer app** (**no SMS** is used to deliver this OTP).
     3. The customer communicates this OTP directly to the Rider.
     4. The Rider enters the OTP in the Rider app.
     5. Shared Backend validates the OTP against: (a) the correct **order**, (b) the **currently assigned Rider**, (c) the **`DELIVERY` operation**, and (d) the **current delivery state and credential validity**.
     6. Only successful server-side verification may consume the credential and mark the order as `DELIVERED`.
     7. Offline delivery completion remains **prohibited**.
     8. This delivery OTP is **entirely separate** from **`DEC-01` SMS OTP authentication**.
   - **Proposed Security Requirements:** Single-use credential; secure unpredictable generation; bound to the correct order and `DELIVERY` operation; invalidated after successful use; protected against replay and cross-order use; Backend-authoritative validation and audit logging.
   - **Parameters Still `OPEN` (NOT Approved — Requires Later Owner Approval):** OTP length and format *(Rider's local `DeliveryOtpValidator` currently checks `4..8` alphanumeric, but the authoritative format is not frozen)*; expiration duration (`TTL`); maximum verification attempts and lockout behavior; regeneration rules and invalidation of previous OTPs; and whether QR (`DEC-10`) and OTP (`DEC-11`) credentials may coexist or must replace each other.
3. **Single-Use, Atomic Consumption & Anti-Replay:**
   - Once either QR or OTP succeeds on Backend, Backend atomically consumes the credential, transitions authoritative state to `DELIVERED`, and returns a unique `serverConfirmationId`. Subsequent submissions are idempotent only for the matching `idempotencyKey`, otherwise rejected (`ALREADY_USED` / `ALREADY_DELIVERED`).
4. **Idempotency & Safe Retry Semantics (Fixing Existing Bug):**
   - **Rule:** If a QR/OTP submission failed due to *local offline / client connect timeout* (no server receipt), retrying the **same submission with the same `idempotencyKey` and proof payload** (`POST /verify`) MUST be allowed. Only use status polling (`GET /verifications/{idempotencyKey}`) when the client received `202 Pending` or a post-send socket/read timeout where the server may have processed the request.
   - **Rule:** Switching from QR to OTP while `PENDING_SERVER_ACK` is strictly client-offline (or unconfirmed) must either check server status first, or explicitly abandon/replace the unsent local pending state once confirmed not `VERIFIED` on the server.
5. **Offline Exceptional Verification Policy (`DEC-12` — `APPROVED — INITIAL LAUNCH` Policy; Technical/Operational Details `OPEN`):**
   - **Approved Initial-Launch Rules:**
     1. Online Backend verification remains **mandatory** for successful delivery completion.
     2. If internet connectivity is unavailable and QR (`DEC-10`) / OTP (`DEC-11`) verification cannot reach the Backend, the Rider app may record a failed verification attempt locally.
     3. The local record MUST represent an **exceptional/pending verification event**, **NOT** a successful delivery.
     4. The order MUST **NOT** transition to `DELIVERED` locally or offline.
     5. The delivery remains **active and reserved** for the currently assigned Rider (`DEC-09`).
     6. The Rider **cannot accept another delivery** while this delivery remains unresolved (`DEC-09`).
     7. When connectivity returns, the pending exceptional event MUST be submitted or synchronized with the Backend.
     8. **Only an authorized Backend resolution** may determine the final delivery outcome and release the Rider's active-delivery restriction.
   - **Mandatory Restrictions & Integrity Rules:**
     - Never treat local evidence (customer confirmation, photo, GPS coordinates, or Rider notes) as proof or independent authorization of delivery completion.
     - Never automatically mark the order `DELIVERED` after synchronization, and never automatically release the Rider's active delivery on local recording or sync.
     - Preserve auditability and prevent duplicate event processing (idempotency).
   - **Mandatory Five-State Distinction (`DEC-12` Local-to-Final Separation):**
     1. **Local State:** Rider persists an offline failed verification (`PENDING_SERVER_ACK` in `delivery_verifications`) and/or a local exceptional record (`PENDING_SYNC` in `exceptional_delivery_outbox`); order stays active (`ARRIVED_AT_DROPOFF`), never `DELIVERED`, and QR/OTP bypass + duplicate outbox writes are blocked (`DuplicateIgnored`).
     2. **Pending Sync:** `exceptional_delivery_outbox` remains `PENDING_SYNC` while connectivity or backend gateway is unavailable (`RiderViewModel` triggers initial-online & reconnect retry in R4.1.7; durable `WorkManager` scheduling remains `OPEN`). Rider stays `ON_DELIVERY` and blocked from new offers (`DEC-09`).
     3. **Backend Ingestion Acknowledgment:** Backend accepts the outbox payload and returns `supportCaseId`, transitioning Rider outbox to `SYNCED` (`isAwaitingBackendResolution = true`). **Ingestion acknowledgment ONLY** — NOT `DELIVERED`, NOT proof from local evidence, and **must NOT** release the Rider (`exceptionalActiveLockNotice` remains shown).
     4. **Authoritative Backend Resolution:** Admin/Backend adjudicates the unresolved case (`exceptional_cases`, `SERVER_CONFLICT_PENDING_RESOLUTION`) per `EXT-06` / `DEC-14` (`OPEN`). *(No push/sync path exists in Rider R4.1.7 yet to retrieve this state.)*
     5. **Final Delivery Completion / Closure:** Only an explicit authorized Backend final outcome (`DELIVERED` with `serverConfirmationId`, `CANCELLED`, or authorized release) synced back to Rider closes the order and releases the Rider's `DEC-09` single-active-delivery restriction.
   - **Details Remaining `OPEN` (Do Not Invent or Freeze):** Exact exceptional event categories and reason codes; required evidence per category; whether photos, GPS, timestamps, or notes are required or optional (`DEC-13`); retry policy and synchronization scheduling; escalation and Admin intervention workflow (`DEC-14`/`EXT-06`); authorized resolution outcomes and who may approve them; customer notification and dispute handling; timeout and prolonged unresolved-delivery policy; data retention and privacy requirements; and exact API, DTO, database, and state-transition contracts.

### Cross-App QR Security & Reliability Requirements (Pickup & Customer Delivery QR)
1. Cryptographically secure, unpredictable random token (**at least 128 bits of entropy**).
2. Token must **not** contain personal or sensitive data (PII).
3. Store only a **secure token hash or equivalent protected representation** server-side where practical *(final token encoding and hashing algorithms remain **`OPEN`** pending technical review)*.
4. Server-side generation only (client apps only render or scan Backend-issued credentials).
5. Bind credential to the correct **order** and specific operation (`PICKUP` vs. `DELIVERY`).
6. Validate authenticated **Rider identity** and **current assignment** (preventing previous-Rider, cross-order, and cross-operation use).
7. **Single-use** enforcement (credential invalidated upon successful verification).
8. **Expiration and controlled renewal** (preventing multiple simultaneously valid credentials; exact TTL **`OPEN`**).
9. **Atomic verification and consumption** so concurrent scans cannot double-confirm or leak reused credentials.
10. **Idempotent** request handling for transient network failures (failed network requests never consume the QR or mark `DELIVERED`).
11. Explicit error handling and Rider-facing error codes for expired, invalid, already-consumed, wrong-order, wrong-operation, and previous/wrong-Rider credentials.
12. Auditable server timestamps and privacy-controlled audit trail recording **both successful and rejected** verification outcomes (without exposing PII or raw secrets).

---

## 5. Cash on Delivery (COD) Lifecycle Rules

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION]` `RiderDeliveryEntity` v4 stores `expectedCodCentimes: Long`, `reportedCashCollectedCentimes: Long?`, and `codCollectionStatus: CodCollectionStatus` (`NOT_APPLICABLE`, `UNKNOWN_UNREPORTED`, `REPORTED_BY_RIDER_UNVERIFIED`, `LEGACY_MIGRATED_UNVERIFIED`). `EarningsCalculator` separates earnings from expected/reported COD.
- `[TECHNICAL RISK]` Rider UI currently has **no cash-collected input screen/dialog**, so `reportedCashCollectedCentimes` stays `null` (`UNKNOWN_UNREPORTED`) on new COD deliveries, and there is no platform-confirmed or settlement ledger model.

### Target COD Lifecycle `[PROPOSED DESIGN]`
1. **Expected COD (`expectedCodCentimes: BIGINT`):** Immutable snapshot from the Customer order (`0` for `PREPAID`).
2. **Rider-Reported Cash (`reportedCashCollectedCentimes: BIGINT?`):**
   - For `CASH_ON_DELIVERY` orders, before or alongside submitting dropoff verification (or exceptional escalation), Rider UI MUST require the rider to confirm the exact cash collected (default prompt matching expected amount, with explicit edit/shortage/zero-cash option + note).
   - Never treat delivery completion alone as proof of full cash collection.
3. **Platform-Confirmed COD (`platformConfirmedCodCentimes: BIGINT?`):**
   - Initialized on server review/verification. If `reportedCashCollectedCentimes != expectedCodCentimes` (shortage or excess), backend flags `COD_DISCREPANCY_OPEN` for Admin dispute resolution (`[EXTERNAL APPLICATION DEPENDENCY]`).
4. **Settlement & Reconciliation:**
   - Every confirmed COD delivery generates a debit obligation on the rider's COD ledger (`cod_ledger_entries`), cleared only by recorded cash handover at hub/bank or approved earnings-offset settlement (`cod_settlements` batch).
5. **Cancellation / Failed Delivery Effects:**
   - If cancelled before dropoff (`CANCELLED`), `expectedCodCentimes` obligation is voided (`0` cash due; physical food/return handling follows `[UNRESOLVED BUSINESS DECISION]`).
6. `[UNRESOLVED BUSINESS DECISION]` Legal/financial rules for COD shortages, fake bills, customer refusal at door, maximum uncollected COD cap before dispatch pause, and whether COD can be offset against rider delivery payouts. *(Requires Moroccan accounting, tax, and labor legal review.)*

---

## 6. Earnings, Adjustments & Settlement Rules

### Current Baseline
- `[VERIFIED CURRENT IMPLEMENTATION]` `EarningsCalculator` computes `baseFeesCentimes + tipsCentimes` from local Room `rider_deliveries` (`DELIVERED` only), grouping by `today`, `thisWeek`, and `allTime` in centimes.

### Target Rules `[PROPOSED DESIGN]`
- **Authoritative Financial Ledger:** Local `EarningsCalculator` remains a UI/offline-mirror helper, NOT the legal accounting record. The backend PostgreSQL `rider_earnings_ledger` is the single source of truth.
- **Ledger Entry Types:**
  - `DELIVERY_FEE` (credit) — recorded only on server-confirmed `DELIVERED` (or approved cancellation fee `[UNRESOLVED BUSINESS DECISION]`).
  - `CUSTOMER_TIP` (credit) — authoritative amount from Customer payment/order (`[EXTERNAL APPLICATION DEPENDENCY]`).
  - `INCENTIVE_BONUS` / `CORRECTION_CREDIT` (credit).
  - `ADJUSTMENT_DEBIT` / `COD_OFFSET` (debit, subject to `[UNRESOLVED BUSINESS DECISION]` & local legal review).
- **Settlement Periods & Payouts:** Payout batches (`payout_batches`) group settled ledger entries into immutable payout statements (`PENDING -> PROCESSING -> PAID / FAILED`) visible in a future Rider Payouts view.
- `[UNRESOLVED BUSINESS DECISION]` Fee pricing formula (flat vs. distance-tiered), cancellation compensation, tip timing/guarantee, payout cadence (weekly/biweekly), and tax/invoice obligations under Moroccan law *(requires Moroccan tax/accounting review)*.

---

## 7. Offline Authority Matrix `[PROPOSED DESIGN]`

| Action | Allowed Offline? | Offline State & Guardrail | Server Confirmation Required Before Final State? |
|---|---|---|---|
| Toggle `ONLINE_IDLE` | **No** | Dispatch requires live server heartbeat & connectivity. | **Yes** (strictly online). |
| Toggle `OFFLINE` (no active delivery) | **UI Intent Queued / Local Safe** | Local UI may pause, but server must sync offline transition on reconnect. | **Yes** to stop server dispatch cleanly. |
| Accept / Decline `DeliveryOffer` | **No** | Short-lived exclusive lease; must succeed atomically on server. | **Yes** (`409` if expired/claimed). |
| Stage `ARRIVED_AT_PICKUP` / `ARRIVED_AT_DROPOFF` | **Conditional (`DEC-07` `OPEN`)** | If permitted offline, queue ordered stage event with client timestamp + GPS; **never** fabricate server timestamps. | **Yes** for shared Customer visibility. |
| Confirm Restaurant Pickup (`ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`) via Pickup QR (`DEC-06`) | **No** | Rider scans Merchant's Backend-issued pickup QR; **MUST NOT** advance to `EN_ROUTE_TO_DROPOFF` without authoritative Backend confirmation. | **Yes — Mandatory (`DEC-06`).** |
| Complete Delivery (`DELIVERED`) via Customer QR/OTP (`DEC-10` / `DEC-11` / `DEC-12`) | **No** | Online Backend verification mandatory; failed network requests MUST NOT consume the QR or OTP credential or mark `DELIVERED`; **MUST NOT** transition local or server delivery to `DELIVERED` without valid `serverConfirmationId`. | **Yes — Mandatory.** |
| Record / Sync Offline Exceptional Event (`DEC-12`) | **Yes (Local Pending Event)** | Records local failed/exceptional attempt (never `DELIVERED`), keeps delivery active & reserved (`DEC-09`), blocks new offers, syncs on reconnect without auto-completing or auto-releasing; retry scheduling & reason/evidence rules remain `OPEN`. | **Yes — Authorized Backend resolution required for final outcome & release.** |
| GPS Location Fixes | **Yes (Bounded Buffer)** | Captured locally, uploaded in batches when online; rejected by dispatch eligibility if stale. | **Yes** for live tracking & eligibility. |
| Financial Earnings / COD Settlement | **Read Cache Only** | Displays last synced server state clearly marked if stale/offline. | **Yes — Mandatory.** |

---

## R4.1.9 Business Rule & Safeguard Reconciliation (2026-12-19)

All approved rules (`DEC-01`, `DEC-02`, `DEC-06`, `DEC-09`, `DEC-10`, `DEC-11`, `DEC-12`) remain strictly preserved; `DEC-13`–`DEC-17` were **not** implemented.

- **`DEC-09` / `RISK-07` (`PARTIALLY MITIGATED`):** Local Rider actions remain prohibited from transitioning deliveries to `CANCELLED` or releasing the active-delivery lock. `DeliveryLifecycleEngine.applyServerCancellation()` is reserved strictly for future authoritative Backend cancellation/reassignment sync and yields zero earnings/history credit (`toCompletedDelivery() == null`).
- **`DEC-10` / `DEC-11` / `RISK-01` (`RESOLVED`):** Guaranteed-offline `PENDING_SERVER_ACK` attempts (`NETWORK_UNAVAILABLE`, never transmitted) may be explicitly cancelled via `cancelOfflinePendingAttempt()` while preserving `attemptCount` and `remainingOtpAttempts`. Server-ambiguous pending attempts (`SERVER_ERROR` / `PendingOnServer`) lock QR↔OTP switching and preserve their original `idempotencyKey`.
- **`DEC-12` / `RISK-06` (`PARTIALLY MITIGATED`):** Durable WorkManager retry (`ExceptionalOutboxSyncWorker`) retries `PENDING_SYNC` outbox records without ever fabricating `SYNCED`, `supportCaseId`, or `DELIVERED`, and without releasing the active-delivery lock. Authoritative Backend resolution outcomes (States 4/5) remain **`BLOCKED`**.
- **`DEC-15` / `DEC-16` / `RISK-03` (`OPEN`):** COD collection UX remains unimplemented pending owner approval.
