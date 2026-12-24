# SPEC-01 — Pickup QR Security Threat Model (`DEC-06`)

> **Document Status:** `PROPOSED — SPEC ONLY (NOT APPROVED, NOT IMPLEMENTED)`  
> **Scope:** Merchant-to-Rider pickup handover (`ARRIVED_AT_PICKUP → EN_ROUTE_TO_DROPOFF`).  
> **Companion Docs:** `DEC-06-PICKUP-QR-CONTRACT.md`, `PICKUP-QR-API-PROPOSAL.md`, `DEC-06-OWNER-DECISIONS.md`.

---

## 1. Assets & Trust Boundaries

**Protected Assets:**
- Integrity of physical food/parcel handover (preventing stolen or misassigned orders).
- Order & delivery state machine (`ARRIVED_AT_PICKUP → EN_ROUTE_TO_DROPOFF`).
- Rider liability & payout attribution (cancellation/compensation tied to pickup per `DEC-08`).
- Merchant inventory & fraud metrics.
- Customer/Rider PII (must not leak through QR payloads or logs).

**Trust Boundaries:**
1. **Merchant Web/PWA (`EXT-04`) ↔ Supabase Backend:** Untrusted browser client; merchant role and branch ownership must be verified server-side.
2. **Physical Display ↔ Rider Camera:** Vulnerable to shoulder-surfing, photography, screenshot forwarding, and glare/substitution.
3. **Rider Android App ↔ Supabase Backend:** Untrusted mobile client (can be rooted/proxied/replayed); client-supplied IDs, clocks, and local parses are never authoritative.
4. **Pickup Operation ↔ Customer Delivery Operation:** Strictly isolated security domains (`PICKUP` vs. `DELIVERY`).

---

## 2. Threat Analysis & Mitigations

| ID | Threat | Attack Vector | Risk | Required Mitigation (Server-Authoritative) |
|---|---|---|---|---|
| **T-01** | **Client-Side Pickup Tap Bypass** | Rider taps legacy `advance_delivery_stage(..., 'EN_ROUTE_TO_DROPOFF')` directly via API client/proxy. | **Critical** | Backend `advance_delivery_stage` MUST reject `EN_ROUTE_TO_DROPOFF` (server enforcement once deployed; see `OD-04`). Only the pickup verification RPC may execute this transition. |
| **T-02** | **Cross-Operation QR Reuse** | Attacker presents a Customer delivery QR (`DEC-10`) at pickup or a Merchant pickup QR at dropoff. | **Critical** | Separate URI/JSON markers (`pickup-verify` vs. `delivery-verify`), separate DB `scope` (`PICKUP` vs. `DELIVERY`), and separate verification RPCs. Never accept a token across scopes. |
| **T-03** | **Token Replay (Post-Pickup)** | Attacker photographs the QR and replays it later to trigger duplicate transitions or spoof logs. | **High** | Atomic conditional update (`WHERE consumed_at IS NULL`) inside a Postgres transaction. Second distinct request returns `token_already_used` (or `pickup_already_completed`); same `(idempotency_key, rider_id, delivery_id)` returns cached success response. |
| **T-04** | **QR Screenshot / Remote Sharing** | Merchant emails/WhatsApps a QR screenshot to an accomplice Rider or keeps a printed photo. | **High** | Short server-enforced TTL (`OD-01`), single-use consumption, automatic revocation on regeneration/reassignment/cancel, and optional future mitigation (dynamic animated countdown / visual watermark in Merchant PWA). Note: optional geofence/proximity check is documented as a future decision (`OD-08`), never client-trusted alone. |
| **T-05** | **Wrong Rider / Account Sharing** | Non-assigned Rider scans a valid pickup QR for another Rider's delivery. | **Critical** | Backend verifies `auth.uid() = delivery.rider_id` and `riders.account_status = 'ACTIVE'` under row lock. Returns `unauthorized_rider` and logs rejected attempt. |
| **T-06** | **Wrong Delivery / Order Swap** | Rider assigned to Order A scans QR for Order B (at the same busy restaurant). | **High** | Token row is bound to exact `(order_id, delivery_id, merchant_id)`. Server checks match against locked `p_delivery_id`; returns `wrong_delivery` (without leaking Order B metadata). |
| **T-07** | **Wrong Merchant Spoofing** | Compromised Merchant B attempts to generate a QR for Merchant A's order. | **Critical** | Issuance RPC checks authenticated user's merchant membership & `order.merchant_id == caller_merchant_id`. Verification RPC re-checks `token.merchant_id == order.merchant_id`. |
| **T-08** | **Brute-Force / Token Enumeration** | Attacker guesses pickup tokens against the verification RPC. | **Critical** | Minimum 192–256 bits CSPRNG entropy (10^57+ space), SHA-256 hash stored at rest, constant-time/index lookup by hash, plus per-rider and per-delivery rate limiting (`OD-03`). |
| **T-09** | **Stale Token After Reassignment / Cancel** | Rider 1 is unassigned after seeing/copying QR; Rider 2 is assigned. Or order is cancelled while QR is visible. | **High** | Reassignment or cancellation triggers DB revocation (`revoked_at = now()`) of all active `PICKUP` tokens for that delivery. |
| **T-10** | **Clock Skew Bypass** | Rider sets device clock backwards to make an expired QR appear valid. | **Medium** | Expiration checked exclusively against Postgres `now()`. Device clock is never sent or trusted for expiration. |
| **T-11** | **Offline Bypass / Fake Local Pickup** | Rider turns off internet and forces app to advance to `EN_ROUTE_TO_DROPOFF`. | **High** | App refuses local transition without server confirmation. Offline state clearly blocks pickup completion. |
| **T-12** | **PII Leakage via QR or Logs** | Customer name, phone, address, or raw token appears in QR image, Crashlytics, or Logcat. | **Medium** | QR contains opaque token (and optional non-PII format version) only. Client & server logs emit outcome/error code only — never raw tokens, full QR URIs, or PII. |
| **T-13** | **Race Condition (Double Submit / Concurrent Riders)** | Two concurrent RPC calls arrive during network jitter or rapid reassignment. | **High** | `SELECT ... FOR UPDATE` row locking on delivery & token rows in deterministic lock order inside a single SQL transaction, plus unique constraint on `(delivery_id, idempotency_key)` for pickup confirmation records. |
| **T-14** | **Merchant Browser Caching / Shared Tablet Exposure** | Browser service worker or history caches old QR payloads on a shared restaurant tablet. | **Medium** | Issuance responses return `Cache-Control: no-store`. Merchant PWA holds active QR in memory only (never `localStorage`/`IndexedDB`/SW cache) and clears it on `PICKED_UP`, expiry, logout, or tab close. |
| **T-15** | **DoS via Repeated QR Regeneration** | Malicious or buggy Merchant loop rapidly invalidates tokens so Rider cannot scan. | **Medium** | Rate-limit issuance/regeneration per order and merchant staff user (`OD-03`), with clear cooldown message. |

---

## 3. Audit Logging Requirements

Record **every** issuance, revocation, confirmation, and rejected scan in an append-only server audit table:
- `event_id`, `event_type` (`ISSUED` | `REVOKED` | `CONFIRMED` | `REJECTED`), `operation_scope` (`PICKUP`), `delivery_id`, `order_id`, `merchant_id`, `actor_user_id`, `actor_role`, `outcome_code`, `idempotency_key` (if provided), `server_created_at`.
- **Forbidden in audit logs:** raw QR token, customer/rider phone numbers, addresses, full request URLs containing query tokens.
- Retention period subject to Moroccan CNDP / legal review (cross-ref `gate-01-moroccan-legal-accounting-review-register.md`).

---

## 4. Security Verification Matrix (Future Implementation Tests)

- Submitting a Customer `DEC-10` QR to the pickup RPC must return `invalid_token` / `wrong_scope` and leave stage at `ARRIVED_AT_PICKUP`.
- Submitting a valid pickup QR from a different signed-in Rider must return `unauthorized_rider` without revealing order details.
- Calling `advance_delivery_stage(..., 'EN_ROUTE_TO_DROPOFF')` directly after `OD-04` enforcement must fail server-side.
- Replaying an already-consumed token with a new `idempotency_key` must return `token_already_used`.
- Retrying with the **same** `(idempotency_key, rider_id, delivery_id)` after simulated timeout must return the original success confirmation without duplicate audit rows.
- Scanning a token revoked by regeneration, reassignment, or cancellation must return `token_revoked` / `token_expired`.
- Verifying token expiration with device clock rewound 24h must still return `token_expired`.
