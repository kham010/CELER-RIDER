# Awideg Rider — GATE-01 Decision Brief: `DEC-15` (Rider COD Cash Collection Reporting at Dropoff)

> **Document Status:** `GATE-01` Owner Decision Brief — **UNDECIDED / AWAITING EXPLICIT OWNER APPROVAL**  
> **Phase Scope:** Documentation and analysis only. Zero Kotlin, Room, SQL, Backend, or UI changes made.  
> **Monetary Convention:** All currency amounts use integer Moroccan dirham centimes (`Long` in Kotlin / `BIGINT` in PostgreSQL; `1 MAD = 100 centimes`). Floating-point monetary calculations are strictly prohibited.  
> **Companion Documents:** `gate-01-dec-16-cod-discrepancy-liability-decision-brief.md`, `gate-01-dec-17-cod-settlement-payout-decision-brief.md`, `gate-01-moroccan-legal-accounting-review-register.md`, `GATE-01-FINAL-REPORT.md`.

---

## 1. Decision Objective

Define the authoritative **product, UX, and data-capture rules** governing how and when a Rider reports cash collected at customer dropoff on `CASH_ON_DELIVERY` (`COD`) orders — ensuring clear separation between:
- **Expected COD** (immutable order amount owed by the Customer),
- **Rider-reported cash collected** (provisional Rider attestation),
- **Platform-confirmed cash** (authoritative Backend verification/reconciliation), and
- **Rider earnings** (`baseDeliveryFeeCentimes + tipCentimes`, completely separate from COD custody).

This decision does **not** settle financial liability (`DEC-16`) or cash handover/payout netting (`DEC-17`).

---

## 2. Current Verified Implementation Baseline

Verified directly against `app/src/main/java/`, `app/schemas/com.example.data.local.RiderDatabase/4.json`, and `EarningsCalculatorTest.kt` (no assumptions about proposed PostgreSQL schemas):

| Layer | Verified Current State | What Is NOT Implemented |
|---|---|---|
| **Room v4 (`rider_deliveries`)** | `expectedCodCentimes: Long` (`INTEGER NOT NULL`), `reportedCashCollectedCentimes: Long?` (`INTEGER`, nullable), `codCollectionStatus: CodCollectionStatus` (`TEXT NOT NULL`). Identity hash `f98251bfda1abc3b467cf4b0aba900e9`. | No `platformConfirmedCodCentimes`, `cashDiscrepancyReason`, `codReportedAtMillis`, `codRevisionCount`, `orderId`, or `riderId` columns. |
| **`CodCollectionStatus` Enum** | `NOT_APPLICABLE`, `UNKNOWN_UNREPORTED`, `REPORTED_BY_RIDER_UNVERIFIED`, `LEGACY_MIGRATED_UNVERIFIED`. | No `PARTIAL_REPORTED`, `ZERO_REPORTED`, `REFUSED`, `DISCREPANCY_OPEN`, `PLATFORM_CONFIRMED`, `SETTLED`, or `VOIDED_CANCELLED` states. |
| **`RiderDeliveryEntity` Mapping** | `PREPAID` forces `expectedCodCentimes = 0L`, `reportedCashCollectedCentimes = 0L`, `codCollectionStatus = NOT_APPLICABLE`. `COD` defaults to `reportedCashCollectedCentimes = null`, `UNKNOWN_UNREPORTED`. | No rider-editable cash-reporting transition or correction audit trail. |
| **Repositories (`LocalDeliveryVerificationRepository.kt:655-663`, `LocalRiderDispatchRepository.kt:163-182`)** | Pass existing `currentEntity.reportedCashCollectedCentimes` and `codCollectionStatus` straight through on delivery completion. | **Zero input path exists.** Every newly accepted COD delivery stays `reportedCashCollectedCentimes = null` / `UNKNOWN_UNREPORTED` (`RISK-03`). |
| **`DeliveryVerificationModels.kt`** | Contains `ExceptionalDeliveryReason.CUSTOMER_REFUSED_OR_DISPUTE` (one of 6 local reasons). | No structured COD amount/discrepancy fields on `QrVerificationRequest`, `OtpVerificationRequest`, or `ExceptionalDeliveryRequest`. |
| **Rider UI (`RiderDeliveriesScreen.kt:948-969`, `RiderEarningsScreen.kt:570-649, 770-804`)** | Displays `expectedCodCentimes` on active COD cards; separates `reportedCodCashCollectedCentimes` and `codUnreportedCount` from `totalEarningsCentimes` in Earnings; shows `codUnreportedLabel` when `null` or `UNKNOWN_UNREPORTED`. | No cash confirmation dialog, amount input field, partial/zero selector, correction flow, or refusal-reason form in `DeliveryVerificationScreen`. |
| **Domain Subtlety (`EarningsCalculator.kt:29`)** | Uses pure `Long` centimes math. Checks `reported != null` (not `codCollectionStatus != UNKNOWN_UNREPORTED`), whereas UI screens check both. | Reconcile this guard when future statuses (`ZERO_REPORTED` vs. `UNKNOWN_UNREPORTED`) are added. |
| **Backend (`/v1` API Draft)** | `r4-api-contract-draft.md:100-101,114` provisionally lists `reportedCashCollectedCentimes` and `cashDiscrepancyReason`. | **0 frozen endpoints**; `UnwiredBackendVerificationGateway` always returns `NetworkError`. |

---

## 3. Unresolved Questions Requiring Owner Decision

| # | Question | Core Consideration / Edge Case |
|---|---|---|
| **Q15-1** | **When must the Rider report cash collected?** | Before QR/OTP submission (gating verification), bundled atomically inside the `POST /verify` call, or as a separate post-verification step (risking uncollected cash after `DELIVERED`)? |
| **Q15-2** | **Is cash reporting mandatory for every COD delivery?** | Mandatory explicit confirmation (`!= null` integer >= 0) vs. optional (leaving `UNKNOWN_UNREPORTED` possible, weakening auditability). |
| **Q15-3** | **How is the expected COD amount displayed?** | Always prominent, immutable, formatted in MAD from integer `expectedCodCentimes` (e.g., `180.00 MAD` = `18000L`), visibly distinct from Rider earnings. Should expected COD remain visible inside the verification modal? |
| **Q15-4** | **How is the actual collected amount entered?** | Pre-filled confirmation matching `expectedCodCentimes` with an `"Edit / Report difference"` toggle vs. blind/blank numeric entry requiring the Rider to count and type the amount manually. |
| **Q15-5** | **Is partial collection (`0 < reported < expected`) permitted?** | Allowed during `DELIVERED` verification (auto-opening a discrepancy case under `DEC-16`), allowed **only** via the exceptional workflow, or blocked entirely (must either collect 100% or refuse delivery)? |
| **Q15-6** | **How is zero collection (`0L` centimes) represented?** | Must **never** conflate `0L` (*Rider explicitly attested zero cash collected*) with `null` (*unreported / unknown*). Requires explicit semantic status (`ZERO_REPORTED` / refusal code) vs. `UNKNOWN_UNREPORTED`. |
| **Q15-7** | **Can a Rider correct a submitted amount?** | No self-edit after Backend acceptance (Admin correction only with immutable audit trail), time-bounded edit window before shift close/settlement, or single correction request creating a pending adjustment ticket? |
| **Q15-8** | **Does customer refusal require a separate workflow?** | Mandatory routing to `CUSTOMER_REFUSED_OR_DISPUTE` exceptional escalation (blocking `DELIVERED` and QR/OTP completion until Backend resolution under `DEC-12`/`DEC-16`), vs. allowing `DELIVERED` with `reported = 0L`? |
| **Q15-9** | **What happens if the app closes or loses connectivity during reporting?** | Under `DEC-12`, offline dropoff cannot mark `DELIVERED`. Should a draft/provisional reported amount persist locally inside Room (`exceptional_delivery_outbox` / pending verification draft) across app restart so the Rider doesn't lose entered data, clearly tagged `UNVERIFIED` / `PROVISIONAL`? |
| **Q15-10** | **Which values are provisional vs. Backend-confirmed?** | Confirm invariant: Rider-entered `reportedCashCollectedCentimes` is always provisional (`REPORTED_BY_RIDER_UNVERIFIED`) until Backend records acceptance and reconciliation (`platformConfirmedCodCentimes` / settlement receipt under `DEC-17`). |

---

## 4. Practical Options, Trade-Offs & Consequences

### Option A — Mandatory Pre-Filled Confirmation Inside Dropoff Verification + Separate Refusal/Shortage Escalation
- **Workflow:** On `COD` orders inside `DeliveryVerificationScreen`, before submitting QR (`DEC-10`) or in-app OTP (`DEC-11`), show a mandatory attestation card pre-filled with `expectedCodCentimes` (`"Confirm cash received: 180.00 MAD"`). A secondary action (`"Different amount / Customer refused"`) routes partial (`< expected`), excess (`> expected`), or zero (`0L`) collection to an explicit discrepancy/refusal flow (`CUSTOMER_REFUSED_OR_DISPUTE` or discrepancy reason + note) rather than silently completing standard `VERIFIED`.
- **Advantages:** Fast for the ~90%+ happy-path full-payment orders; guarantees `reportedCashCollectedCentimes != null` on every COD completion; cleanly distinguishes `0L` from `null`; aligns naturally with `DEC-12` offline lock and `DEC-16` strict shortfall gate; low typo rate.
- **Disadvantages:** Confirmation-bias risk (hurried Rider taps "Confirm" without double-checking exact cash); requires clear warning copy explaining the Rider is attesting cash actually held; adds one UI step before QR/OTP submit.
- **Operational & Technical Consequences:** Atomic bundle in `POST /verify` (`reportedCashCollectedCentimes`, `expectedCodSnapshotCentimes` check, `attestationAcceptedAtMillis`, `idempotencyKey`); separate `POST /exceptional` path for refusal/shortfall; additive Room v5 columns for draft persistence across crashes/offline drops.

### Option B — Mandatory Blank ("Blind") Numeric Entry on Every COD Delivery
- **Workflow:** Rider must type the exact integer MAD/centimes actually counted (no pre-fill) before submitting QR/OTP verification. Submitting `0L` or `< expected` triggers a required reason code (and routes to discrepancy review or refusal escalation per `DEC-16`).
- **Advantages:** Stronger anti-rubber-stamping control (forces Rider to actively count and enter cash received); reduces accidental attestation of expected cash when a Customer paid short; strong audit trail for high-value COD orders.
- **Disadvantages:** Higher dropoff friction and slower handover times; increased fat-finger/decimal typo rate (e.g., typing `1800` instead of `18000` centimes); requires careful numeric centime formatting UX (FR/EN/AR separators) and Rider correction workflow (`Q15-7`).
- **Operational & Technical Consequences:** Requires strict integer-centime input parser (zero `Double` parsing!) + sanity-check confirmation dialog whenever `|entered - expected| > 0`; higher Admin correction volume if `Q15-7` forbids Rider self-edits.

### Option C — Mandatory Pre-Filled Confirmation + Allow Partial/Excess Directly on QR/OTP Verify
- **Workflow:** Same pre-filled attestation card as Option A, **except** if Rider edits the amount to `!= expected` (`0 < reported < expected` or `reported > expected`), the app permits completing QR/OTP verification while automatically flagging a server-side `DISCREPANCY_OPEN` ticket for Admin review (`DEC-16` Option B). Only `0L` / full customer refusal routes to `CUSTOMER_REFUSED_OR_DISPUTE` (preventing `DELIVERED`).
- **Advantages:** Prevents Rider from getting stuck `ON_DELIVERY` (`DEC-09` lock) during minor change-making shortfalls (e.g., 5.00 MAD missing change); keeps Customer handover fast; preserves full discrepancy visibility for Admin.
- **Disadvantages:** Lets orders become `DELIVERED` before payment is fully settled, increasing bad-debt/dispute exposure if `DEC-16` prohibits partial completion; creates edge cases when Customer later disputes that they paid in full.
- **Operational & Technical Consequences:** Requires Backend to accept `reported != expected` inside `POST /verify` and atomically create both a `VERIFIED` delivery record and a `DISCREPANCY_OPEN` financial case (plus Customer receipt notification showing the reported shortfall!).

### Option D — Hybrid Threshold Rule (Pre-Filled Normal + Blind Entry for High-Value COD)
- **Workflow:** Pre-filled attestation for standard COD orders below a configurable server-provided centime threshold (e.g., `highValueCodThresholdCentimes: BIGINT` — value TBD by owner); blank numeric re-entry for orders at or above that threshold.
- **Advantages:** Balances dropoff speed on routine low-value meals with stronger counting accuracy on large cash orders.
- **Disadvantages:** Slightly more complex UX and server config to maintain; Riders may perceive inconsistent prompts; threshold must be tuned with real order-value data.
- **Operational & Technical Consequences:** Requires `highValueCodThresholdCentimes` in `GET /v1/rider/me` or offer/delivery payload; same atomic `POST /verify` and offline draft persistence as Option A.

### Disallowed Non-Option (Flagged for Integrity)
- **Implicit Assumption (`collected == expected` with zero Rider input):** Explicitly **rejected as incompatible** with the existing R4.0 financial integrity invariant (*"never treat delivery completion as automatic proof of cash collection"*).

---

## 5. Offline, Crash-Recovery & Provisional-Data Guarantees

Regardless of which option above the owner selects:
1. **Integer Centimes Only:** Input parsing must convert user input deterministically into `Long` centimes (never `Double`/`Float`).
2. **Crash / Offline Draft Safety:** Persist any in-progress cash attestation locally (`draftReportedCodCentimes`, `draftReason`) inside Room scoped to `deliveryId` (or cleared on authoritative terminal sync) so process death does not wipe input.
3. **Never Confuse Draft with Authoritative State:** While offline (`DEC-12`), a saved reported amount is strictly **local & provisional** (`UNVERIFIED`), never marks `DELIVERED`, never releases the `DEC-09` active-delivery lock, and never updates confirmed ledger balances.
4. **Post-Submit Corrections:** Immutable event history — even if a Rider correction window is approved (`Q15-7`), the original submitted amount must be preserved alongside the superseding revision (never overwritten silently).
5. **Cross-App Receipt Consistency:** If Customer disputes the cash amount, Backend must preserve what the Rider reported, what the Customer order expected, and the server timestamp (`audit_events`).

---

## 6. Legal & Accounting Review Requirements

Refer to `docs/r4.1/gate-01-moroccan-legal-accounting-review-register.md` for full entries:
- **`LEG-04` (Consumer Refusal & Payment Disputes):** Validity of recording customer refusal/partial payment and informing the Customer of the reported amount (`Q15-5`, `Q15-8`).
- **`LEG-06` (Accounting & Settlement Evidence):** Whether Rider's in-app digital attestation (with timestamp + idempotency key) suffices as an operational record alongside subsequent cash handover receipts (`Q15-2`, `Q15-7`, `Q15-10`).
- **`LEG-07` & `LEG-08` (CNDP Data Protection & Retention):** Retention duration and access control for Rider cash-reporting records, discrepancy notes, and revision logs.

---

## 7. Recommended Option — `[PROPOSED]`

**`[PROPOSED — NOT APPROVED]`:** **Option A** (mandatory pre-filled attestation inside `DeliveryVerificationScreen` bundled atomically with QR/OTP `POST /verify`, explicit `0L` vs. `null` separation, immutable submission with Admin-only correction flow — or single flagged revision request — and separate `CUSTOMER_REFUSED_OR_DISPUTE` routing for customer refusal/shortage), **provided** `DEC-16` confirms whether minor shortfalls may auto-escalate or must block `DELIVERED`.

*Rationale:* Balances courier speed in high-volume meal delivery with zero silent `UNKNOWN_UNREPORTED` gaps, preserves exact `Long` centime discipline, avoids accidental `DELIVERED` on unpaid orders, and fits cleanly into existing `DEC-10`/`DEC-11`/`DEC-12` flows. *(Owner may instead choose Option B, C, or D.)*

---

## 8. Explicit Owner Approval Block (Undecided)

> **Do NOT treat any field below as approved until explicitly signed off by the project owner.**

| Field | Status / Decision Entry |
|---|---|
| **DEC-15 Overall Status** | `OPEN — AWAITING OWNER APPROVAL` |
| **Selected Option (`A` / `B` / `C` / `D` / Custom)** | `[ ] UNDECIDED` |
| **Reporting Timing (`Q15-1`: Pre-QR / Bundled / Post)** | `[ ] UNDECIDED` |
| **Mandatory on Every COD Delivery (`Q15-2`)** | `[ ] UNDECIDED` |
| **Partial Collection Allowed During `VERIFIED`? (`Q15-5`)** | `[ ] UNDECIDED` *(must match `DEC-16`)* |
| **Rider Self-Correction Allowed Post-Submit? (`Q15-7`)** | `[ ] UNDECIDED` *(e.g., No / Time-window / Revision request)* |
| **Customer Refusal Requires Separate Flow? (`Q15-8`)** | `[ ] UNDECIDED` |
| **High-Value Blind-Entry Threshold (if Option D)** | `[ ] N/A / UNDECIDED` *(in integer centimes `BIGINT`)* |
| **Owner Approver / Date** | `______________________ / ____-__-__` |
