# SPEC-01 — DEC-06 Owner Decisions Log

> **Document Status:** `APPROVED — SPEC-01-IMPL EXECUTION AUTHORIZED (NO-COST PATH; PRODUCTION CHANGES REQUIRE VERIFIED TESTS)`  
> **Approved Date:** `2026-12-24`  
> **Rule:** Owner approved the `SPEC-01` recommendations for `OD-01` through `OD-10`, with **`OD-05` explicitly set to Option B** (independent `PICKUP`-scoped Merchant-assisted OTP; never reusing Customer `DEC-11` OTP). The owner subsequently authorized execution of SPEC-01-IMPL using a no-cost workflow. Do not create paid Supabase branches. Production database changes remain gated on isolated validation and review.

> **Verification Note:** Because external conversation text referenced by the owner is not present in this workspace, the recorded values below reflect the `SPEC-01` recommended defaults documented in this file (plus `OD-05` Option B as explicitly instructed). Exact minor numeric constants (e.g., `OD-08` audit proximity radius, `OD-05` OTP cooldown) should be confirmed during `SPEC-01-IMPL` plan review if they differed.

| ID | Decision Topic | Approved Decision | Status | Security / Operational Trade-off |
|---|---|---|---|---|
| **OD-01** | **Pickup QR Token TTL & Renewal** | **5 minutes** server-enforced TTL; manual **Refresh QR** button (or auto-refresh only while screen is visible). | **APPROVED** | Balances screenshot-sharing protection with kitchen usability. |
| **OD-02** | **QR Payload Format** | **Option A — URI:** `awideg://pickup-verify?v=1&t=<opaque>` (distinct authority from Customer `delivery-verify`, zero PII). | **APPROVED** | Compact QR matrix scans reliably on dim/cracked screens. |
| **OD-03** | **Rate Limiting & Lockout** | **5 invalid pickup scans / 5 min** (60s cooldown) per `(rider, delivery)`; **5 QR regenerations / 10 min** per `(merchant, order)`. | **APPROVED** | Blocks brute-force and regeneration DoS without penalizing honest glare retries. |
| **OD-04** | **Backend Enforcement Cutover** | **Option A — Hard-block** `advance_delivery_stage(..., 'EN_ROUTE_TO_DROPOFF')` on backend at launch (coordinated with Rider & Merchant launch). | **APPROVED** | Completely closes `T-01` tap-only bypass. |
| **OD-05** | **Merchant-Assisted OTP Fallback** | **Option B — Independent `PICKUP`-scoped OTP** shown inside Merchant Web/PWA (6 digits, 3 max attempts, 5-min TTL, server-verified). **NEVER** reuse Customer `DEC-11` OTP. | **APPROVED** | Handles broken cameras/glare safely while keeping pickup and dropoff domains strictly isolated. |
| **OD-06** | **Support Escalation Workflow** | Reuse **DEC-12 escalation pattern**: Rider remains locked on active delivery until Admin resolves via Admin Web (`EXT-06`). | **APPROVED** | Prevents silent self-release fraud; relies on Admin SLA. |
| **OD-07** | **Offline Pickup Policy** | **Option A — Strict online-only block** at pickup (cannot transition to `EN_ROUTE_TO_DROPOFF` offline; zero Room v5 migration). | **APPROVED** | Eliminates offline fraud and preserves Room v4 schema unchanged. |
| **OD-08** | **Optional GPS Proximity Check** | **Option B — Audit-only soft flag** if Rider GPS exceeds configured threshold from pickup pin (never hard-blocks handoff). | **APPROVED** | Adds fraud observability without blocking handoffs on poor indoor GPS. |
| **OD-09** | **Error Detail Exposure** | Return distinct `wrong_delivery` / `wrong_merchant` codes **only** after verifying `auth.uid() == delivery.rider_id`; unauthorized callers always receive generic `unauthorized_rider`. | **APPROVED** | Actionable UX at busy multi-order counters without leaking data to unauthorized callers. |
| **OD-10** | **Demo Mode in Release Builds** | Restrict Demo Mode & mock classes to `debug` / internal QA build variants before public Play launch. | **APPROVED** | Eliminates simulation/mock code paths from production APKs. |

---

## Sign-Off Checklist (Gate to Authorize Code Implementation)

- [x] Owner approved `OD-01` through `OD-10` (with `OD-05` Option B independent `PICKUP` OTP). *(2026-12-24)*
- [x] Owner authorized `SPEC-01-IMPL` execution using a no-cost workflow; paid Supabase branches are not authorized. *(2026-12-24)*
- [ ] Backend team reviews and deploys `issue_pickup_qr`, `revoke_pickup_qr`, `confirm_pickup_by_qr`, `confirm_pickup_by_otp`, `issue_pickup_otp` (or unified issuance payload), `get_pickup_attempt_status` (+ RLS, audit table, and `OD-04` cutover).
- [ ] Merchant Web/PWA (`EXT-04`) owner confirms QR + independent OTP display, `no-store` memory-only handling, expiry countdown, and RBAC readiness.
- [ ] Rider Android implementation phase (`SPEC-01-IMPL`) authorized separately with zero Room v4 changes.
