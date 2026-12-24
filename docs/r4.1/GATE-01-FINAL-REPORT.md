# Awideg Rider — GATE-01 Final Report: COD Financial Decisions & Moroccan Legal Review Readiness

> **Document Status:** `GATE-01` Final Synthesis — **ALL DECISIONS `OPEN / UNDECIDED`**  
> **Phase Scope:** Strictly documentation and analysis. **Zero** Kotlin, Java, Gradle, Manifest, XML, Room schema/migration, SQL/PostgreSQL, Backend, Supabase, or UI changes were made.  
> **Approval Disclaimer:** Nothing in `GATE-01` approves `DEC-15`, `DEC-16`, `DEC-17`, or `DEC-13`+. All recommendations are explicitly marked **`[PROPOSED — NOT APPROVED]`**. No claim of Moroccan legal, tax, labor, accounting, or CNDP compliance is made.  
> **Monetary Convention:** All currency amounts in this package use integer Moroccan dirham centimes (`Long` in Kotlin / `BIGINT` in PostgreSQL; `1 MAD = 100 centimes`). Floating-point monetary calculations are strictly prohibited.

---

## 1. Executive Summary & Deliverable Index

`GATE-01` prepares the Awideg Rider project for explicit owner sign-off and external Moroccan professional review on the three P0 Cash-on-Delivery (COD) financial decisions identified by the `R4.1.10` audit:

| Deliverable | File Path | Status |
|---|---|---|
| **`DEC-15` Brief** (Cash Collection Reporting at Dropoff) | `docs/r4.1/gate-01-dec-15-cod-collection-decision-brief.md` | `OPEN — AWAITING OWNER APPROVAL` |
| **`DEC-16` Brief** (Discrepancies, Cash Exposure & Liability) | `docs/r4.1/gate-01-dec-16-cod-discrepancy-liability-decision-brief.md` | `OPEN — AWAITING OWNER APPROVAL & LEGAL REVIEW` |
| **`DEC-17` Brief** (Settlement, Handover & Payout Netting) | `docs/r4.1/gate-01-dec-17-cod-settlement-payout-decision-brief.md` | `OPEN — AWAITING OWNER APPROVAL & LEGAL/TAX REVIEW` |
| **Moroccan Legal / Tax / Accounting / CNDP Register** | `docs/r4.1/gate-01-moroccan-legal-accounting-review-register.md` | `OPEN — ALL 8 ITEMS (LEG-01–LEG-08)` |
| **GATE-01 Final Report** (this document) | `docs/r4.1/GATE-01-FINAL-REPORT.md` | `COMPLETE — STOPPED FOR OWNER REVIEW` |

**Baseline Integrity:** Project code, Room database `awideg_rider_db` v4 (identity hash `f98251bfda1abc3b467cf4b0aba900e9`), and the `R4.1.10` verified test baseline (`152/152` JVM unit tests passing across `30` XML suites) remain **completely untouched**.

---

## 2. Cross-Decision Consistency Analysis (`DEC-15` + `DEC-16` + `DEC-17`)

### 2.1 Detected Contradictions, Drift & Cross-Decision Tensions

| # | Conflict / Tension Found | Exact Location / Evidence | Required Alignment Before `SPEC-01` / `R4.2` |
|---|---|---|---|
| **C-1** | **Premature payout-offset wording** | `docs/r4/r4-business-rules.md:274` mentions *"approved earnings-offset settlement"* inside a `[PROPOSED DESIGN]` paragraph. | Treat as **non-authoritative drift**. No netting/offset is approved; `DEC-17` (`Q17-8`) and `LEG-03`/`LEG-05` must decide whether Option A, B, or C applies. |
| **C-2** | **API draft ahead of Data Model draft** | `docs/r4/r4-api-contract-draft.md:100-101,114` includes `reportedCashCollectedCentimes` and `cashDiscrepancyReason` on `POST /verify` / `POST /exceptional`, while `docs/r4/r4-data-model-and-sync.md` lacks `cash_discrepancy_reason`, `cod_discrepancies`, `cod_settlements`, `rider_cash_cap_centimes`, and receipt/handover schemas. | Freeze both drafts together only inside `SPEC-01` *after* `DEC-15`/`16`/`17` owner sign-off. |
| **C-3** | **Implicit `DEC-15` Option A assumption** | `docs/r4/r4-business-rules.md:269` assumes cash entry is required before/alongside verification. | `DEC-15` Options A, B, C, and D all remain open until owner selection. |
| **C-4** | **`DEC-15` ↔ `DEC-16` partial-payment coupling** | Allowing `0 < reported < expected` during standard QR/OTP `VERIFIED` (`DEC-15` Option C) contradicts blocking shortfalls at dropoff (`DEC-16` Option A). | Owner **must** select matching pairs: **`DEC-15` A/B/D ↔ `DEC-16` A** (or C with variance rule), OR **`DEC-15` C ↔ `DEC-16` B**. |
| **C-5** | **`EarningsCalculator.kt:29` guard nuance** | `EarningsCalculator.kt:29` checks `reported != null` only, whereas `RiderEarningsScreen.kt:772` and `RiderDeliveriesScreen.kt:1138` check both `reported != null` **and** `codCollectionStatus != UNKNOWN_UNREPORTED`. | Align domain guard when adding future `ZERO_REPORTED`, `PARTIAL_REPORTED`, and `DISCREPANCY_OPEN` states so `0L` (*explicitly zero collected*) is never conflated with `null` (*unknown*). |
| **C-6** | **`DEC-12` offline invariant ↔ `DEC-15` reporting** | Offline dropoff cannot mark `DELIVERED` or release `DEC-09`. | Any offline cash entry may only persist as a local provisional draft (`UNVERIFIED`), never confirming cash custody or completing the delivery. |
| **C-7** | **`DEC-08` (post-pickup cancellation) ↔ `DEC-16` (`S16-6`)** | `DEC-08` (`OPEN`) governs Rider compensation after pickup cancellation; `DEC-16` (`S16-6`) governs voiding the COD obligation and food return/disposal. | Decide together before coding cancellation COD reversal logic. |
| **C-8** | **`DEC-18` (pricing/tips/cadence) & `DEC-14` (SLA/fee hold) ↔ `DEC-17`** | `DEC-17` cannot finalize when delivery fees become `PAYABLE`, payout cadence, or digital-tip crediting without `DEC-18` and `DEC-14`. | Resolve `DEC-14` and `DEC-18` prior to locking `payout_batches` business rules. |
| **C-9** | **`DEC-03` (suspension) ↔ `DEC-16` (`COD_CAP_EXCEEDED`)** | `DEC-03` (`OPEN`) covers account suspension mid-delivery. | Keep **operational cash-cap dispatch pause** (`COD_CAP_EXCEEDED`) strictly distinct from **punitive account suspension** and never drop an active delivery (`DEC-09`). |
| **C-10** | **`DEC-13` (photo/signature POD) ↔ `DEC-16` / `DEC-17` evidence** | `DEC-13` (`OPEN`) controls whether photos, deposit-slip scans, or incident documents may be uploaded. | Do not require photo evidence in `DEC-15`/`16`/`17` schemas until `DEC-13` and `LEG-07`/`LEG-08` (CNDP) clear it. |

### 2.2 Shared Canonical Data Requirements (All Integer Centimes)

Future `SPEC-01` API payloads and PostgreSQL DDL should share one consistent integer-centime vocabulary across `DEC-15`, `DEC-16`, and `DEC-17` (zero `Double`/`Float`/`REAL` monetary columns):

| Field / Concept | Type | Owner / Mutability | Purpose |
|---|---|---|---|
| `orderId`, `deliveryId`, `riderId` | Immutable IDs (`UUID`/string) | Backend-assigned | Cross-app join keys (order-bound per `DEC-10`, delivery-attempt scoped per `DEC-09`). |
| `expectedCodSnapshotCentimes` | `BIGINT` (`Long`, `>= 0`) | Immutable snapshot at assignment/acceptance | Protects Rider & audit trail from mid-delivery menu/promo edits (`S16-8`). |
| `reportedCashCollectedCentimes` | `BIGINT?` (`Long?`, `null` = unknown) | Rider-submitted provisional attestation (immutable once accepted; revisions append) | Captures exact centimes Rider attested holding (`0L` ≠ `null`). |
| `platformConfirmedCodCentimes` | `BIGINT?` (`Long?`) | Backend / Finance-confirmed only | Authoritative verified custody value after receipt/reconciliation. |
| `shortageCentimes` / `overageCentimes` | `BIGINT` (`Long`, `>= 0`) | Server-derived from integer subtraction | Tracks `max(0, expected - reported)` and `max(0, reported - expected)`. |
| `riderCashCapCentimes` | `BIGINT` (`Long`) | Server config (`DEC-16` `S16-9`) | Drives soft warning & `COD_CAP_EXCEEDED` dispatch hold (no hardcoded APK constant). |
| `codCollectionStatus` | Enum | Server-authoritative (Rider holds provisional copy) | Tracks lifecycle (`NOT_APPLICABLE`, `UNKNOWN_UNREPORTED`, `REPORTED_BY_RIDER_UNVERIFIED`, future `ZERO_REPORTED` / `PARTIAL_REPORTED` / `DISCREPANCY_OPEN` / `PLATFORM_CONFIRMED` / `VOIDED_CANCELLED`). |
| `discrepancyId` / `discrepancyStatus` | ID + Enum | Backend / Admin (`DEC-16`) | Isolates open shortage, overage, refusal, loss/theft, and Customer dispute cases. |
| `settlementId`, `receiptId`, `depositReference` | Immutable IDs / refs | Finance / Hub Staff (`DEC-17`) | Links physical/bank cash handover to verified custody ledger entries. |
| `payoutBatchId`, `bankTransferRef` | Immutable IDs / refs | Finance / Admin (`DEC-17`) | Links gross earnings (`DELIVERY_FEE` + digital `CUSTOMER_TIP`) to completed payout. |
| `idempotencyKey` | Client-generated UUID | Rider / Admin client per mutation | Guarantees retry safety across flaky mobile networks. |

### 2.3 Financial States, Ownership Boundaries & Authorization Matrix

| Action / Mutation | Rider App | Backend (Server-Authoritative) | Admin / Hub Cashier | Senior Approver (Maker-Checker) | Required Server Control & Audit |
|---|---|---|---|---|---|
| Display `expectedCodSnapshotCentimes` | Read-only | Sets snapshot on offer/accept | Read-only (Admin override creates audit event) | Approves invoice mismatch (`S16-8`) | Immutable snapshot + `audit_events`. |
| Submit `reportedCashCollectedCentimes` | Submits provisional attestation (`DEC-15`) | Validates `>= 0`, order/rider ownership, state, & `idempotencyKey` | Read-only | N/A | Atomic check inside `POST /verify` or `POST /exceptional`; `audit_events`. |
| Save offline draft cash amount | Local Room draft only (`UNVERIFIED`) | Never receives until reconnect | Never sees until synced | N/A | Cannot set `DELIVERED` or clear `DEC-09`. |
| Open discrepancy / refusal / loss case | Submits trigger (`CUSTOMER_REFUSED_OR_DISPUTE`, shortage, loss note) | Creates `cod_discrepancies` (`OPEN_PENDING_REVIEW`), preserves original entry | Triages & collects context | Mandatory for `CASH_LOSS_INCIDENT` / high-value cases | Append-only `audit_events` + `actor_id` + server timestamp. |
| Assign legal liability / write-off / adjustment | **Forbidden** | **Forbidden automatically** | Prepares proposal only | **Required** (dual approval above TBD centime threshold + legal basis) | `audit_events` + written justification + reference to policy/legal ruling. |
| Confirm COD cash handover receipt | **Forbidden** (cannot self-settle!) | Validates role, amount, & `idempotencyKey`; posts reversing custody entry | Confirms receipt (`finance_cashier`/`hub_manager`) | Dual approval above TBD threshold | Unique `receiptId` + deposit ref + `audit_events`. |
| Apply `COD_CAP_EXCEEDED` hold | Displays banner only | Evaluates unsettled exposure vs. `riderCashCapCentimes` | Views hold; requests override | Approves temporary override | Logged separately from `DEC-03` punitive suspension. |
| Credit earnings & execute `payout_batches` | Read-only view | Calculates `Long` fees + digital tips; enforces `DEC-17` separation/offset rule | Prepares `DRAFT` batch | Approves batch & records `PAID` transfer ref | Append-only `rider_earnings_ledger` + `idempotencyKey` + `audit_events`. |

### 2.4 Idempotency, Append-Only Audit & Unresolved-Dispute Rules

1. **Idempotency Keys (Mandatory):** Every financial mutation — `POST /verify` (with cash attestation), `POST /exceptional`, Rider revision requests, `cod_settlements` receipt confirmations, discrepancy adjustment postings, and `payout_batches` execution/confirmation — **must** enforce server-side `idempotencyKey` deduplication returning the original committed result on retry (never double-counting cash or double-paying fees).
2. **Append-Only Ledgers & Audit Trail:** `cod_ledger_entries`, `rider_earnings_ledger`, and `audit_events` must be **`INSERT`-only** (corrections use linked reversing/adjusting entries carrying `actor_id`, `actor_role`, `reason_code`, `source_entity_id`, `previous_value_centimes`, `new_value_centimes`, and authoritative server timestamp — never silent `UPDATE`/`DELETE`).
3. **Unresolved Disputes Remain Non-Destructive:** While a `cod_discrepancies` case stays `OPEN_PENDING_REVIEW`:
   - The system **never** auto-marks liability to Rider, Customer, or Merchant.
   - The system **never** auto-deducts or auto-nets the disputed centimes against Rider earnings.
   - Undisputed earnings remain clearly separated from the isolated disputed balance (`DEC-16` `S16-7`, `LEG-03`).
   - Any active unresolved delivery stays locked under `DEC-09` / `DEC-12` until Backend issues an authoritative resolution.

---

## 3. End-to-End Integer-Centime COD Scenario (Illustrative Only — Zero Floating-Point)

> **Scenario Purpose:** Demonstrates how `DEC-15`, `DEC-16`, and `DEC-17` fit together with exact `Long` / `BIGINT` centimes (`1 MAD = 100 centimes`). **Does NOT pre-approve any option.**

**Setup — Order `#AWD-2048` (`CASH_ON_DELIVERY`):**
- `expectedCodSnapshotCentimes` = **`18000L`** (`180.00 MAD`)
- `baseDeliveryFeeCentimes` = **`1500L`** (`15.00 MAD`)
- `digitalTipCentimes` = **`500L`** (`5.00 MAD`, paid in-app; kept strictly separate from cash COD)
- Rider total potential earnings = `1500L + 500L` = **`2000L`** (`20.00 MAD`)
- Illustrative server config (`TBD` by owner): `riderCashCapCentimes` = **`100000L`** (`1,000.00 MAD`)

| Step | Actor | State / Action | Integer-Centime Ledger Impact (`BIGINT`) |
|---|---|---|---|
| **1. Assign & Accept** | Backend + Rider | `DEC-09` active delivery locked; immutable COD snapshot attached. | Custody owed: `0L`. Earnings payable: `0L`. Snapshot: `expectedCod = 18000L`. |
| **2. Restaurant Pickup** | Merchant + Rider | `DEC-06` Pickup QR verified online (`IN_TRANSIT`). | Custody owed: `0L`. Earnings payable: `0L`. |
| **3. Dropoff Shortfall Event** | Customer + Rider | Customer hands over only **`15000L`** (`150.00 MAD`), missing **`3000L`** (`30.00 MAD`). | *Provisional fact:* `reportedCashCollected = 15000L`, `shortage = 3000L`. |
| **3a. Branch if `DEC-15` A + `DEC-16` A** *(not yet approved)* | Rider + Backend | Standard QR/OTP `DELIVERED` is **blocked**. Rider submits `POST /exceptional` (`idempotencyKey = uuid-101`, `reported = 15000L`, `shortage = 3000L`). Delivery stays active under `DEC-09`/`DEC-12` until Backend decides. | No `DELIVERED` fee posted yet (`earnings = 0L`). Discrepancy case `#DSC-901` opened (`3000L` isolated, `liability = UNDETERMINED`). |
| **3b. Branch if `DEC-15` C + `DEC-16` B** *(not yet approved)* | Rider + Backend | Rider submits `POST /verify` (`idempotencyKey = uuid-101`, `reported = 15000L`, `shortage = 3000L`). Backend atomically marks `DELIVERED` + opens `#DSC-901` + notifies Customer receipt shows `15000L` reported / `3000L` short. | `cod_ledger`: `+15000L` provisional custody held, `3000L` isolated dispute. `earnings_ledger`: `+1500L` fee + `+500L` digital tip = `2000L` (pending payout rule). |
| **4. Admin Dispute Review** | Admin (`finance_admin`) + Senior Approver | Reviews Customer statement & Rider notes on `#DSC-901`. *Under both options:* **zero automatic Rider deduction**. Example resolution records Merchant/Platform promo error of `3000L` (or approved adjustment backed by written rule) + `audit_events` entry. | `cod_ledger` discrepancy closed: `3000L` cleared by adjusting entry (`actor_id`, `reason_code`, `idempotencyKey = uuid-202`). Rider owed cash = **`15000L`**. |
| **5. Cash Handover (`DEC-17`)** | Rider + Hub Cashier (`hub_manager`) | Rider hands over **`15000L`** cash at authorized hub. Cashier verifies notes & confirms `cod_settlements` receipt `#RCP-441` (`idempotencyKey = uuid-303`). | Three-way match: `expected_adjusted = 15000L`, `reported = 15000L`, `received = 15000L`, `variance = 0L`. `cod_ledger`: `-15000L` settlement credit → **Unsettled COD custody = `0L`**. |
| **6. Separate Earnings Payout (`DEC-17` Option A — `[PROPOSED]`)** | Finance Admin | Weekly `payout_batches` `#PAY-12` (`idempotencyKey = uuid-404`) pays Rider's gross finalized earnings by bank transfer (`RIB`, ref `TXN-88219`). | `earnings_ledger`: `-2000L` payout debit → **Payable balance = `0L`**. Gross paid = **`2000L`** (`20.00 MAD`). **Zero automatic COD netting.** |

---

## 4. Downstream Dependencies Assessment

| Downstream Workstream | Direct Dependency on `GATE-01` | What Must Wait for `GATE-01` + Legal Sign-Off | What Can Proceed Independently Right Now |
|---|---|---|---|
| **Rider COD UI & Local Room v5 (`MIGRATION_4_5`)** | High (`DEC-15`, `DEC-16`) | Final cash-input UX (pre-filled vs. blind vs. hybrid), partial-payment gating, `COD_CAP_EXCEEDED` banner, refusal/shortage screens, cash-handover receipt UI, new `CodCollectionStatus` values. | Local hygiene (`LOCAL-01`): move `data/mock/` out of `src/main`, guard `SharedNotificationFixtures` seeding, restrict `applyServerCancellation()`, wire runtime location permission launcher. |
| **Backend `/v1` API Specification (`SPEC-01`)** | **Blocking** for financial endpoints | Freezing `POST /verify` / `POST /exceptional` COD fields, `cod_discrepancies` DTOs, `COD_CAP_EXCEEDED` error code, `cod_settlements`, `payout_batches`, receipt schemas, RBAC roles. | Drafting **non-financial** `/v1` specs for `DEC-01` auth/session, `DEC-06` Pickup QR, `DEC-09` single-active-delivery locking, `DEC-10`/`11` QR/OTP contracts, and `DEC-12` exceptional ingestion. |
| **PostgreSQL Schema & Financial Migrations** | **Blocking** | DDL for `cod_ledger_entries`, `cod_discrepancies`, `cod_settlements`, `rider_earnings_ledger`, `payout_batches`, `audit_events`, and `rider_cash_cap_centimes`. | Non-financial identity, dispatch, and verification-attempt schema exploration (`EXT-01` / `EXT-04`). |
| **Admin Finance & Dispute Web UI (`EXT-06` / `EXT-07`)** | **Blocking** | Dispute review queues, maker-checker thresholds, cash-handover confirmation screens, receipt PDF/numbering, payout batch approval UI. | Repo discovery / ownership confirmation of Admin Web codebase. |
| **Rider Earnings & Payout Screens** | High (`DEC-17`, `DEC-18`) | Unsettled COD custody card, handover receipts list, payout batch history, disputed-balance isolation card, net vs. gross display (if Option B/C chosen). | Minor visual polish + reconciling `EarningsCalculator.kt:29` guard to prepare for future statuses (keep current Room v4 math unchanged). |
| **Customer Order & Payment Status (`EXT-02`)** | Medium-High (`DEC-15`, `DEC-16`) | Customer receipts showing partial payment/shortfall, refusal/cancellation notifications, overage refund/credit UX, Customer dispute submission flow. | External repo inspection (`EXT-02`) and non-COD delivery QR/OTP UI alignment. |
| **Reconciliation, Tax & Audit SOPs** | **Blocking** | Three-way match cadence, bank deposit slip verification, VAT/withholding/invoicing format, retention schedule, CNDP hosting choice. | Compiling documentation bundle for Moroccan lawyer & *Expert-Comptable*. |

**Can `SPEC-01` and `R4.2` start now?**
- **Full `SPEC-01` freeze & any `R4.2` COD/financial coding: NO — blocked** until `DEC-15`, `DEC-16`, `DEC-17` are approved by the owner and `LEG-01`, `LEG-02`, `LEG-03`, `LEG-05`, `LEG-06` (+ `LEG-07`/`LEG-08` prior to `RIB`/KYC/production hosting) have written Moroccan professional sign-off.
- **Independent non-financial work: YES** — `LOCAL-01` Android hygiene, non-financial `DEC-06`/`DEC-09`/`DEC-10`/`DEC-11`/`DEC-12` contract specs, and external repo inspections (`EXT-02`, `EXT-04`, `EXT-06`, `EXT-07`).

---

## 5. Summary of What Remains Unimplemented (Unchanged From `R4.1.10`)

- **Room DB v4 only:** `rider_deliveries` has only `expectedCodCentimes`, `reportedCashCollectedCentimes`, and `codCollectionStatus`. Zero `platformConfirmedCodCentimes`, `cashDiscrepancyReason`, `orderId`, `riderId`, `cod_ledger_entries`, `cod_discrepancies`, `cod_settlements`, `rider_earnings_ledger`, `payout_batches`, or `audit_events`.
- **Zero Rider COD input path (`RISK-03`):** Every newly accepted COD delivery stays `reportedCashCollectedCentimes = null` / `UNKNOWN_UNREPORTED`.
- **Zero `COD_CAP_EXCEEDED` / unsettled-COD / handover / payout UI:** Only display-only earnings summaries separating `totalEarningsCentimes` from `reportedCodCashCollectedCentimes` exist locally.
- **Zero live Backend `/v1` integration:** `UnwiredBackendVerificationGateway` always returns `NetworkError`.
- **All `DEC-13`–`DEC-18` decisions remain `OPEN`.**

---

## 6. Owner Approval Checklist (All `OPEN / UNDECIDED`)

- [ ] **`DEC-15` (Cash Collection Reporting):** Choose Option `A` (`[PROPOSED]`), `B`, `C`, `D`, or custom; confirm timing (`Q15-1`), mandatory entry (`Q15-2`), partial-payment rule (`Q15-5`, **must match `DEC-16`**), post-submit correction rule (`Q15-7`), refusal flow (`Q15-8`), and high-value threshold if Option D.
- [ ] **`DEC-16` (Discrepancies, Exposure & Liability):** Choose Option `A` (`[PROPOSED]`), `B`, `C`, or custom; confirm partial-shortfall gate (`S16-2`), overage rule (`S16-3`), `riderCashCapCentimes` + soft warning % (`S16-9`), accepting deliveries during minor discrepancies (`S16-10`), dual-approval write-off threshold, and interim lost-cash / post-pickup cancellation handling (`S16-5`, `S16-6` / `DEC-08`).
- [ ] **`DEC-17` (Settlement, Handover & Payout Netting):** Choose Option `A` (`[PROPOSED]`), `B`, `C`, or custom; confirm handover frequency (`Q17-1`), authorized channels (`Q17-2`), partial handover (`Q17-11`), receipt confirmer role & dual approval (`Q17-4`), netting/offset (`Q17-8`), digital vs. cash tips (`Q17-7`), and payout cadence (`Q17-13` / `DEC-18`).

---

## 7. Questions Reserved Strictly for Qualified Moroccan Legal, Tax, Accounting & CNDP Review

*(Full details, expertise needed, and required written outputs are in `docs/r4.1/gate-01-moroccan-legal-accounting-review-register.md`.)*

1. **`LEG-01` (Labor / Employment):** Rider engagement classification (employee vs. contractor/auto-entrepreneur/agency) and whether cash caps, `DEC-09` exclusivity, or loss clauses create reclassification risk.
2. **`LEG-02` (Civil / Commercial Liability):** Legal status of COD cash custody, risk of loss (theft, accident, counterfeit, force majeure vs. negligence), and insurance recommendations.
3. **`LEG-03` (Labor & Commercial):** Permissibility and statutory limits of shortage deductions, automatic payout netting/offsetting (`DEC-17` B/C), or freezing undisputed earnings during open disputes.
4. **`LEG-04` (Consumer Protection / E-Commerce):** Customer refusal rights, partial/overpayment notices, expected-COD price mismatches, and dispute-resolution obligations.
5. **`LEG-05` (Tax / *Expert-Comptable*):** Principal vs. agent revenue recognition for COD pass-through, VAT/TVA/withholding rules, invoicing/self-billing, and tax treatment of delivery fees, digital vs. cash tips, bonuses, and cancellation fees.
6. **`LEG-06` (Accounting & Audit):** Adequacy of digital handover receipts, bank deposit slips, maker-checker controls, sequential numbering, and statutory audit trails.
7. **`LEG-07` (CNDP Privacy):** Filings, consent/notices, security controls, and cloud-hosting/cross-border transfer rules for `RIB`, CIN/passport, cash records, dispute notes, and optional photos (`DEC-13`).
8. **`LEG-08` (Retention & RBAC):** Minimum/maximum statutory retention and deletion schedules across financial ledgers, KYC documents, audit logs, and former-Rider data, plus role-based access boundaries.

---

> **Phase Gate Status:** **`GATE-01` COMPLETE — STOPPED.** Awaiting explicit owner decisions on `DEC-15`, `DEC-16`, `DEC-17` and initiation of external Moroccan professional review (`LEG-01`–`LEG-08`). Do **not** begin `SPEC-01`, `R4.2`, or COD/Backend implementation until authorized.
