# SPEC-01 — DEC-06 Merchant-to-Rider Pickup QR Technical Contract

> **Document Status:** `PROPOSED — SPEC ONLY (NOT APPROVED, NOT IMPLEMENTED)`  
> **Decision Reference:** `DEC-06` (Product & operational decision approved in `R4.1.2`; technical parameters, payload format, TTL, fallback rules, and API contracts remain **`OPEN`** until owner sign-off).  
> **Related Decisions:** `DEC-09` (single active delivery), `DEC-10` (Customer delivery QR — strictly separate), `DEC-11` (Customer OTP — strictly separate), `DEC-12` (offline exception policy).  
> **Repository Limitation:** Neither the **Merchant Web/PWA source code (`EXT-04`)** nor the **Supabase SQL / backend source code** is present in this workspace (`[UNVERIFIED — EXTERNAL REPOSITORY]`). Nothing in this specification assumes or fabricates their current implementation.  
> **No Code Modified:** Zero Kotlin files, Room schemas (`awideg_rider_db` v4), Supabase RPCs, or existing production contracts were changed.

---

## 1. Purpose & Baseline Evidence Verified in Rider Repo

| Component | Verified Current State | Evidence |
|---|---|---|
| `DeliveryLifecycleEngine.kt` | `nextStage(ARRIVED_AT_PICKUP)` returns `EN_ROUTE_TO_DROPOFF`. `transition(...)` accepts it with timestamp only. `applyServerCancellation(...)` is `internal` (LOCAL-01). | `domain/DeliveryLifecycleEngine.kt:32, 105-108, 131` |
| `RiderViewModel.kt` | `advanceToNextStage()` blocks `ARRIVED_AT_DROPOFF` behind `VERIFICATION_REQUIRED`, but allows `ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF` with no proof. | `ui/viewmodel/RiderViewModel.kt:420-445` |
| `RiderHomeScreen.kt` / `RiderDeliveriesScreen.kt` | Both render a single tap button (`rider_advance_stage_btn`, `deliveries_advance_stage_btn`) for `ARRIVED_AT_PICKUP`. | `RiderHomeScreen.kt:927-941`, `RiderDeliveriesScreen.kt:764-783` |
| `SupabaseDispatchGateway.kt` | Calls `advance_delivery_stage(p_delivery_id, p_to)`. Does **not** accept a pickup credential or idempotency key. | `data/dispatch/SupabaseDispatchGateway.kt:68-84` |
| `SupabaseRiderDispatchRepository.kt` | Calls `gateway.advanceDeliveryStage(...)` server-first, then updates Room. Never allows `DELIVERED` or `CANCELLED`. | `data/dispatch/SupabaseRiderDispatchRepository.kt:221-257` |
| `DeliveryQrPayloadParser` | **Lives inside `DeliveryVerificationModels.kt`** (not a separate file). Strictly scoped to Customer delivery proof (`awideg://delivery-verify` / `awideg_delivery_proof`). | `domain/verification/DeliveryVerificationModels.kt:149-421` |
| `QrCodeScannerView.kt` | Reusable, payload-agnostic CameraX + ZXing `QRCodeReader` components (`QrFrameDecoder`, `CameraQrPreview`, `ScannerViewfinderOverlay`). | `ui/components/QrCodeScannerView.kt:54-318` |
| `RiderStrings` | At JVM 255-parameter constructor limit. New strings must use a dedicated EN/AR/FR strings file. | Verified repo constraint |
| `RiderDatabase` | `awideg_rider_db` version 4 (`1.json`–`4.json`). Do not modify without separate migration spec. | `data/local/RiderDatabase.kt:19-31` |

---

## 2. Approved End-to-End Pickup Journey

1. Merchant prepares the order and marks it `READY` in the Merchant Web/PWA (`EXT-04`).
2. Merchant requests a pickup verification QR from the backend (backend generates the credential only; Merchant never generates tokens locally).
3. Assigned Rider arrives at the restaurant (`ARRIVED_AT_PICKUP`). Arrival alone is **not** proof of pickup.
4. Rider taps **Verify Pickup / Scanner le QR de retrait / مسح رمز الاستلام** and opens the dedicated Pickup Verification screen.
5. Rider scans the Merchant-displayed QR using the Rider camera (or uses an owner-approved fallback only if defined in `DEC-06-OWNER-DECISIONS.md`).
6. Rider app submits `{ deliveryId, scannedToken, idempotencyKey }` to the **PROPOSED** pickup verification backend RPC (never trusting client-supplied merchant ID, order status, or timestamps).
7. Backend authenticates the Rider, acquires row locks, validates delivery ownership, merchant binding, `READY` status, `ARRIVED_AT_PICKUP` stage, token entropy/hash, expiration, single-use status, and `PICKUP` operation scope.
8. Backend atomically: (a) consumes the pickup token, (b) records an audit log entry, (c) stamps `picked_up_at` using server clock, and (d) transitions the delivery to `EN_ROUTE_TO_DROPOFF`.
9. Rider app updates its authoritative delivery projection to `EN_ROUTE_TO_DROPOFF` **only after** receiving authoritative backend confirmation.

> **Hard Invariant:** The transition `ARRIVED_AT_PICKUP → EN_ROUTE_TO_DROPOFF` MUST NEVER be authorized by an ordinary UI tap or local validation alone.

### Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    actor M as Merchant Web/PWA (EXT-04)
    participant B as Supabase Backend (PROPOSED)
    participant DB as Postgres + RLS (PROPOSED)
    actor R as Rider Android App

    M->>B: Mark order READY & request pickup QR
    B->>DB: Verify merchant role & order ownership
    B->>DB: Revoke prior unused PICKUP token; store SHA-256 hash + exp + scope='PICKUP'
    B-->>M: Opaque pickup QR payload + expiresAtMillis + serverNowMillis
    M->>M: Render QR + live countdown timer

    R->>R: Tap "Verify Pickup" (stage == ARRIVED_AT_PICKUP)
    R->>M: Physically scan displayed QR via CameraX + ZXing
    R->>R: Local structural check ONLY (never proof)
    R->>B: PROPOSED confirm_pickup_by_qr(p_delivery_id, p_token, p_idempotency_key)

    B->>DB: BEGIN TRANSACTION (lock delivery + order + token rows)
    B->>DB: Check auth.uid() == delivery.rider_id & rider ACTIVE
    B->>DB: Check delivery.stage == ARRIVED_AT_PICKUP & order.status == READY
    B->>DB: Check idempotency key (return cached result if same Rider+delivery)
    B->>DB: Match SHA-256(p_token) with scope='PICKUP', merchant, order, delivery
    B->>DB: Check not expired, not revoked, not consumed
    B->>DB: Mark token consumed, write audit log, set stage=EN_ROUTE_TO_DROPOFF, picked_up_at=now()
    B->>DB: COMMIT
    B-->>R: Authoritative ActiveDelivery (EN_ROUTE_TO_DROPOFF) + pickupConfirmationId + serverNowMillis
    R->>R: Persist server snapshot to Room & navigate back to active delivery
    B-->>M: Realtime/poll update: PICKED_UP (hide QR)
```

---

## 3. State Transitions

```mermaid
stateDiagram-v2
    [*] --> EN_ROUTE_TO_PICKUP: Server accept_offer()
    EN_ROUTE_TO_PICKUP --> ARRIVED_AT_PICKUP: Rider taps Arrived (server RPC)
    ARRIVED_AT_PICKUP --> ARRIVED_AT_PICKUP: Invalid / Expired / Wrong QR / Offline (BLOCKED)
    ARRIVED_AT_PICKUP --> EN_ROUTE_TO_DROPOFF: Server-verified Pickup QR (atomic token consume)
    ARRIVED_AT_PICKUP --> CANCELLED: Server-only cancellation (DEC-08)
    EN_ROUTE_TO_DROPOFF --> ARRIVED_AT_DROPOFF: Rider taps Arrived at dropoff (server RPC)
    ARRIVED_AT_DROPOFF --> DELIVERED: Separate Customer QR/OTP (DEC-10/11)
    EN_ROUTE_TO_DROPOFF --> CANCELLED: Server-only cancellation
```

---

## 4. QR Design Comparison & Recommendation

| Design Option | Description | Security Assessment | Recommendation |
|---|---|---|---|
| **Option A — Opaque Server-Stored Random Token (`PROPOSED`)** | 192–256 bits of CSPRNG entropy (Base64url), hashed with SHA-256 at rest in Postgres. Minimal payload (`awideg://pickup-verify?v=1&t=<opaque>` or JSON with `type: "awideg_pickup_proof"`). | Strongest single-use, instant revocation, zero PII, zero signing-key rotation burden, exact DB-level atomic consumption via `UPDATE ... WHERE consumed_at IS NULL`. | **RECOMMENDED (`PROPOSED`)** |
| **Option B — Signed Stateless JWT/JWS** | Server signs `{deliveryId, merchantId, exp, jti}` using HMAC/EdDSA. | Still requires a server DB table to enforce single-use (`jti`) and revocation; larger QR matrix (harder to scan in dim/glare conditions); leaks IDs if decoded. | Not recommended |
| **Option C — Static Order Number / Short Code** | QR encodes `orderNumber` or short predictable string. | Vulnerable to enumeration, guessing, screenshots, and replay. Explicitly prohibited by `R4.1.2`. | **REJECTED** |

### Proposed QR Payload Properties (`PROPOSED — NOT APPROVED`)
- **Zero PII:** Must NOT include customer name, phone, address, order items, prices, rider name, or merchant private keys.
- **Strict Operation Isolation:** Distinct URI host/type (`pickup-verify` / `awideg_pickup_proof` vs. Customer `delivery-verify` / `awideg_delivery_proof`) **AND** server-side `scope = 'PICKUP'` column in DB.
- **No Client Trust:** Even if a payload includes a hint (e.g., short display order number for UX), the backend derives `order_id`, `merchant_id`, and `rider_id` exclusively from the authenticated session and database rows.
- **Storage Security:** Backend stores **only `token_hash = SHA-256(raw_token)`** (never plaintext after initial issuance response). Logs MUST NEVER record raw tokens or full QR strings.

---

## 5. Merchant vs. Rider Responsibilities

| Party | Responsibilities |
|---|---|
| **Backend (Supabase Postgres + RPC)** | Sole issuer/validator/consumer of pickup tokens; enforces auth, RLS, merchant ownership, assigned rider, `READY` state, `ARRIVED_AT_PICKUP` stage, single-use consumption, expiration, revocation on cancel/reassign/regenerate, idempotency, rate limits, and immutable audit trail (success + rejected attempts). |
| **Merchant Web/PWA (`EXT-04`)** | Marks order `READY`; requests issuance/regeneration from backend; displays QR cleanly with high contrast and live countdown; never caches QR in service worker/localStorage or shares via unsecured screenshots; handles expiry/renewal; reflects `PICKED_UP` and removes QR immediately after server confirmation; authorizes only merchant staff belonging to the order's branch. |
| **Rider Android App** | Displays dedicated Pickup QR scanner only at `ARRIVED_AT_PICKUP`; performs local structural pre-check (never treated as proof); submits raw token + stable `idempotencyKey` over TLS; transitions to `EN_ROUTE_TO_DROPOFF` **only** after authoritative backend confirmation; handles offline/error/duplicate states safely without bypassing verification; never logs tokens. |

---

## 6. Fallback Policy Summary (Details Pending Owner Approval)

| Mechanism | Security Impact | Operational Impact | Status |
|---|---|---|---|
| **Primary: Merchant Pickup QR** | High (unpredictable, single-use, server-atomic). | Fast, low friction when screen/camera work. | **APPROVED (`R4.1.2`)** |
| **Fallback A: Merchant-Assisted Short OTP** | Medium (lower entropy; requires strict attempt limit, short TTL, rate limiting, and separate `PICKUP` scope — never reuse Customer `DEC-11` OTP). | Helps when Rider camera is broken or Merchant screen is cracked/glaring. | **`OPEN` — Owner decision required (`OD-05`)** |
| **Fallback B: Support / Admin Escalation** | High (human-verified with audit log; preserves active-delivery lock until resolved). | Slower; depends on Admin Web (`EXT-06`) & support SLA. | **`OPEN` — Owner decision required (`OD-06`)** |
| **Offline Exception** | **Never** authorizes `EN_ROUTE_TO_DROPOFF` locally. Option: either block pickup until online, or allow a pending-sync support escalation event (does not release order or mark picked up). | Protects against offline fraud; impacts basement/low-signal kitchens. | **`OPEN` — Owner decision required (`OD-07`)** |

---

## 7. Acceptance Criteria Checklist (`SPEC-01`)

1. Merchant, Rider, and Backend responsibilities explicitly defined. *(Section 5)*
2. QR tokens are single-use and server-enforced atomically. *(Sections 2, 4; API Proposal)*
3. Expiration enforced exclusively using server clock (`now()`). *(Sections 2, 4; API Proposal)*
4. Delivery & merchant ownership verified server-side. *(Section 2; API Proposal)*
5. Assigned Rider authorization (`auth.uid()` + `ACTIVE`) verified server-side. *(Section 2; API Proposal)*
6. Pickup transition is atomic and server-authoritative. *(Section 2; API Proposal)*
7. Duplicate requests & retries handled safely via idempotency key. *(API Proposal)*
8. Customer delivery QR (`DEC-10`) remains completely independent (separate URI/type, DB scope, RPC, UI screen, domain model). *(Section 4; Android Plan)*
9. Fallback options analyzed without silently choosing policy. *(Section 6; Owner Decisions)*
10. Offline behavior cannot bypass pickup verification. *(Section 6; Android Plan)*
11. All proposed APIs/schemas explicitly labeled `PROPOSED — NOT APPROVED`. *(API Proposal)*
12. All open decisions explicitly listed for owner sign-off. *(`DEC-06-OWNER-DECISIONS.md`)*
