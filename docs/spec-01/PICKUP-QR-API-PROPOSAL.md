# SPEC-01 — Pickup QR Backend API Contract Proposal (`PROPOSED — NOT APPROVED`)

> **WARNING — UNAPPROVED PROPOSAL:** Every RPC name, table concept, parameter name, error code, and JSON field below is **`PROPOSED — NOT APPROVED`**. Do NOT implement these RPCs or modify existing Supabase contracts until owner sign-off on `DEC-06-OWNER-DECISIONS.md`.  
> **Do not assume `advance_delivery_stage` supports pickup verification.** Today (`SupabaseDispatchGateway.kt`), `advance_delivery_stage(p_delivery_id, p_to)` accepts no proof token.

---

## 1. Proposed RPC Inventory

| RPC Name (`PROPOSED`) | Caller | Purpose |
|---|---|---|
| `issue_pickup_qr(p_order_id uuid)` | Merchant Web/PWA (authenticated merchant staff) | Generates or regenerates a short-lived, single-use pickup QR for an order in `READY` status. Revokes any prior unused `PICKUP` token for that order. |
| `revoke_pickup_qr(p_order_id uuid, p_reason text)` | Merchant Web/PWA / System / Admin | Explicitly invalidates any active unused pickup QR (e.g., bag repackaged, suspected leak). |
| `confirm_pickup_by_qr(p_delivery_id uuid, p_token text, p_idempotency_key text)` | Rider Android App (authenticated `ACTIVE` rider) | Validates token, scope, ownership, expiration, and state; atomically consumes token, records audit log, and transitions delivery to `EN_ROUTE_TO_DROPOFF`. |
| `get_pickup_attempt_status(p_delivery_id uuid, p_idempotency_key text)` | Rider Android App | Resolves ambiguous network timeouts before retrying or showing error UI. |

*(Optional future RPC — **only if owner approves `OD-05` fallback**: `confirm_pickup_by_otp(p_delivery_id uuid, p_otp_code text, p_idempotency_key text)`.)*

---

## 2. Proposed Request & Response Examples

### 2.1 `PROPOSED`: `issue_pickup_qr` (Merchant)

**Request:**
```json
{
  "p_order_id": "2c8f7d90-1a2b-4c3d-8e9f-001122334455"
}
```

**Success Response (`200 OK`):**
```json
{
  "qrPayload": "awideg://pickup-verify?v=1&t=k9Xq2pL8mV4nR7wT1zB5cD3fG6hJ0yN2",
  "payloadVersion": 1,
  "scope": "PICKUP",
  "orderNumber": "AW-2048",
  "expiresAtMillis": 1766584800000,
  "serverNowMillis": 1766584500000
}
```
*(No customer PII returned. `Cache-Control: no-store` recommended on HTTP response. Actual TTL depends on `OD-01` — example above illustrates 5 minutes purely as a placeholder.)*

**Proposed Error Codes:** `unauthenticated`, `unauthorized_merchant`, `order_not_found`, `order_not_ready`, `pickup_already_completed`, `order_cancelled`, `rate_limited`.

---

### 2.1b `PROPOSED`: `revoke_pickup_qr` (Merchant / System / Admin)

**Request:**
```json
{
  "p_order_id": "2c8f7d90-1a2b-4c3d-8e9f-001122334455",
  "p_reason": "repackaged_order"
}
```

**Success Response (`200 OK`):**
```json
{
  "orderId": "2c8f7d90-1a2b-4c3d-8e9f-001122334455",
  "revokedCount": 1,
  "revokedAtMillis": 1766584550000,
  "serverNowMillis": 1766584550000
}
```
*(Idempotent: returns `revokedCount: 0` if no active unused `PICKUP` token exists. Proposed error codes: `unauthenticated`, `unauthorized_merchant`, `order_not_found`, `pickup_already_completed`.)*

---

### 2.2 `PROPOSED`: `confirm_pickup_by_qr` (Rider)

**Request:**
```json
{
  "p_delivery_id": "9f1e2d3c-4b5a-4678-9012-abcdef123456",
  "p_token": "k9Xq2pL8mV4nR7wT1zB5cD3fG6hJ0yN2",
  "p_idempotency_key": "550e8400-e29b-41d4-a716-446655440000"
}
```

**Validation Order (Single Transaction with Row Locks):**
1. Require authenticated `auth.uid()` (`unauthenticated`).
2. Require `riders.account_status = 'ACTIVE'` (`rider_not_active`).
3. Validate `p_token` length/format and `p_idempotency_key` non-blank UUID (`invalid_token` / `invalid_request`).
4. Lock `delivery` row (`FOR UPDATE`). If missing → `delivery_not_found`.
5. Verify `delivery.rider_id = auth.uid()` (`unauthorized_rider`).
6. Check idempotency record for `(delivery_id, idempotency_key, rider_id)`:
   - If found with `CONFIRMED` → return identical cached success response (`idempotentReplay: true`).
7. If `delivery.stage = 'EN_ROUTE_TO_DROPOFF'` (or later non-cancelled stage) → `pickup_already_completed` (with authoritative delivery snapshot so client can resync).
8. If `delivery.stage != 'ARRIVED_AT_PICKUP'` → `invalid_stage` (e.g., cancelled or not arrived yet).
9. Lock `order` row (`FOR UPDATE`). Verify `order.status = 'READY'` (`order_not_ready`).
10. Rate-limit check per `(rider_id, delivery_id)` (`rate_limited`).
11. Look up `token_hash = SHA-256(p_token)` (`FOR UPDATE`):
    - Not found OR `scope != 'PICKUP'` → `invalid_token` (or `wrong_scope` — see security note below).
    - `token.delivery_id != delivery.id` OR `token.order_id != order.id` → `wrong_delivery`.
    - `token.merchant_id != order.merchant_id` → `wrong_merchant`.
    - `token.revoked_at IS NOT NULL` → `token_revoked`.
    - `token.consumed_at IS NOT NULL` → `token_already_used`.
    - `token.expires_at <= now()` → `token_expired`.
12. Atomically:
    - `UPDATE pickup_tokens SET consumed_at = now(), consumed_by_rider_id = auth.uid() WHERE id = token.id AND consumed_at IS NULL`
    - `UPDATE deliveries SET stage = 'EN_ROUTE_TO_DROPOFF', picked_up_at = now() WHERE id = delivery.id`
    - Insert idempotency confirmation record & append-only audit log entry.
13. Return authoritative `ActiveDelivery` snapshot (matching existing Stage 7 `ServerActiveDeliverySnapshot` shape where practical) + confirmation metadata.

> **Information-disclosure note:** Decide during backend review whether `wrong_merchant` / `wrong_delivery` should return distinct actionable codes to the authorized assigned Rider (helpful UX when holding the wrong bag at a busy counter) while always returning a generic `unauthorized_rider` before checking token details if the caller does **not** own the delivery.

**Success Response (`200 OK`):**
```json
{
  "pickupConfirmationId": "7a8b9c0d-1234-4567-89ab-cdef01234567",
  "idempotentReplay": false,
  "confirmedAtMillis": 1766584562000,
  "serverNowMillis": 1766584562000,
  "delivery": {
    "deliveryId": "9f1e2d3c-4b5a-4678-9012-abcdef123456",
    "orderNumber": "AW-2048",
    "stage": "EN_ROUTE_TO_DROPOFF",
    "pickedUpAtMillis": 1766584562000,
    "serverNowMillis": 1766584562000
  }
}
```
*(In full implementation, `delivery` should return the same JSON object fields as `get_active_delivery()` so `SupabaseDispatchDtos.kt` can parse it cleanly without drift.)*

---

### 2.3 Proposed Error Response Matrix (Rider Client Mapping)

| Scenario | Proposed Server Code | HTTP / PostgREST | Retryable? | Rider UX Action |
|---|---|---|---|---|
| Duplicate retry with **same** `idempotencyKey` after timeout | `200 OK` (`idempotentReplay: true`) | 200 | N/A | Transition locally using returned `delivery` snapshot. |
| Duplicate scan with **new** `idempotencyKey` after pickup finished | `pickup_already_completed` | 409 | No | Reconcile via `get_active_delivery()`, show "Pickup already confirmed". |
| Token expired (`expires_at <= now()`) | `token_expired` | 400 / 422 | No | Ask Merchant to tap **Refresh QR** and rescan. |
| Token revoked (regenerated / reassigned) | `token_revoked` | 400 / 422 | No | Ask Merchant to display the latest active QR and rescan. |
| Token already consumed (different delivery / replay) | `token_already_used` | 409 | No | Reject scan; prompt support if Rider has not received order. |
| Malformed / unknown / Customer QR (`DELIVERY` scope) | `invalid_token` | 400 | No | Show "Wrong QR code — scan Merchant pickup QR". |
| Valid pickup QR for a different order | `wrong_delivery` | 409 | No | Show "This QR belongs to a different order. Verify bag label." |
| Token merchant != order merchant | `wrong_merchant` | 409 | No | Block pickup; show error and offer support escalation. |
| Caller not assigned Rider | `unauthorized_rider` | 403 | No | Block pickup; trigger `reconcileActiveDelivery()`. |
| Account suspended / pending | `rider_not_active` | 403 | No | Stop tracking & dispatch, show account status notice. |
| Order cancelled or not `READY` | `order_not_ready` / `invalid_stage` | 409 | No | Refresh delivery via `reconcileActiveDelivery()`. |
| Too many invalid scans | `rate_limited` | 429 | After cooldown | Show cooldown timer; do not spin camera submissions. |
| Network drop / timeout | Client `HttpRequestException` / `IOException` | — | **Yes (same `idempotencyKey`)** | Keep `ARRIVED_AT_PICKUP`; offer **Retry** / call `get_pickup_attempt_status`. |

**Representative Proposed Error Envelope (`PROPOSED` — PostgREST RPC raise format):**
```json
{
  "code": "P0001",
  "message": "token_expired",
  "details": "{\"serverNowMillis\":1766584805000,\"retryable\":false}",
  "hint": null
}
```
*(Exact HTTP status mapping and `details` JSON shape must be confirmed against existing Supabase RPC error conventions by the backend team before implementation. Never include raw tokens or other orders' metadata in `message`, `details`, or `hint`.)*

---

### 2.4 Proposed `get_pickup_attempt_status` (Ambiguous Timeout Resolution)

**Request:**
```json
{
  "p_delivery_id": "9f1e2d3c-4b5a-4678-9012-abcdef123456",
  "p_idempotency_key": "550e8400-e29b-41d4-a716-446655440000"
}
```

**Response (`200 OK`):**
```json
{
  "status": "CONFIRMED",
  "pickupConfirmationId": "7a8b9c0d-1234-4567-89ab-cdef01234567",
  "confirmedAtMillis": 1766584562000,
  "delivery": { "...": "same shape as get_active_delivery()" },
  "serverNowMillis": 1766584570000
}
```
Possible `status` values (`PROPOSED`): `CONFIRMED`, `NOT_FOUND`, `PICKUP_ALREADY_COMPLETED`, `DELIVERY_CANCELLED`.

---

## 3. Proposed Database Schema Concept (Reference Only — Not Created)

- **`pickup_tokens`** *(concept only; Supabase backend team owns schema)*:
  - `id uuid PK`, `order_id uuid NOT NULL`, `delivery_id uuid NOT NULL`, `merchant_id uuid NOT NULL`, `scope text NOT NULL CHECK (scope = 'PICKUP')`, `token_hash text UNIQUE NOT NULL`, `issued_by_user_id uuid NOT NULL`, `issued_at timestamptz NOT NULL`, `expires_at timestamptz NOT NULL`, `consumed_at timestamptz NULL`, `consumed_by_rider_id uuid NULL`, `revoked_at timestamptz NULL`, `revocation_reason text NULL`.
  - **RLS:** Zero direct `SELECT/INSERT/UPDATE/DELETE` policies for Rider or Merchant anon/authenticated roles — access strictly via `SECURITY DEFINER` RPCs with explicit `auth.uid()` and role checks.
- **`pickup_verifications`** *(append-only / idempotency ledger)*:
  - Unique `(delivery_id, idempotency_key)` constraint enforcing safe retry deduplication.
- **Change to existing `advance_delivery_stage` (`OD-04`):**
  - Once Merchant Web/PWA and Rider pickup scanner launch, update `advance_delivery_stage` to **reject** `p_to = 'EN_ROUTE_TO_DROPOFF'` (coordinated cutover plan required so older app versions are handled intentionally).
