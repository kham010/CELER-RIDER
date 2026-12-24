# Awideg Rider — GATE-01 Decision Brief: `DEC-16` (COD Discrepancies, Cash Exposure & Financial Liability)

> **Document Status:** `GATE-01` Owner Decision Brief — **UNDECIDED / AWAITING EXPLICIT OWNER APPROVAL**  
> **Phase Scope:** Documentation and analysis only. Zero Kotlin, Room, SQL, Backend, or UI changes made.  
> **Critical Disclaimer:** This brief **does NOT automatically assign financial liability** to the Rider, Customer, or Merchant, and **does NOT assert compliance with Moroccan law**. Every liability, deduction, recovery, and suspension rule requires qualified Moroccan legal/employment/commercial/consumer-protection review.  
> **Monetary Convention:** Integer MAD centimes (`Long` / `BIGINT`, `1 MAD = 100 centimes`). No floating-point currency math.

---

## 1. Decision Objective

Define Awideg's operational handling, evidence capture, dispute escalation, cash-exposure limits, and governance boundaries for **every COD discrepancy scenario** — without conflating reporting facts with legal liability or automatic money deductions.

---

## 2. Current Verified Implementation Baseline

- **Room v4 (`rider_deliveries`):** Only stores `expectedCodCentimes: Long`, `reportedCashCollectedCentimes: Long?`, and `codCollectionStatus` (`NOT_APPLICABLE`, `UNKNOWN_UNREPORTED`, `REPORTED_BY_RIDER_UNVERIFIED`, `LEGACY_MIGRATED_UNVERIFIED`).
- **Exception Reason:** `DeliveryVerificationModels.kt:40` defines `ExceptionalDeliveryReason.CUSTOMER_REFUSED_OR_DISPUTE` locally, which routes into `exceptional_delivery_outbox` (`PENDING_SYNC` -> `SYNCED` ingestion ack only; never marks `DELIVERED`, keeps `DEC-09` active lock).
- **NOT Implemented Anywhere in Code:**
  - Zero `COD_CAP_EXCEEDED` check in `LocalRiderDispatchRepository` or `RiderHomeScreen`.
  - Zero discrepancy statuses (`DISCREPANCY_OPEN`, `SHORTAGE`, `OVERAGE`, `LOST_STOLEN`, `DISPUTED`).
  - Zero Admin dispute arbitration workflow (`EXT-06` / `EXT-07` unverified).
  - Zero cash-exposure / unsettled-COD counter (`EarningsCalculator` tracks `reportedCodCashCollectedCentimes` total, **not** unsettled cash owed after handovers).
  - Zero cancellation-after-pickup COD voiding/return flow (`DEC-08` `OPEN`).

---

## 3. Strict Six-Layer Separation of Concerns

To prevent software bugs or unlawful automatic charges, `DEC-16` policies and future backend services must keep these **six concerns strictly separate**:

| Layer | Meaning | Example | Automated? | Legal/Admin Gate |
|---|---|---|---|---|
| **1. Operational Reporting** | Capturing what the Rider says happened (facts/numbers) | `reportedCashCollectedCentimes = 15000L` vs. `expected = 18000L` | Rider submits; server stores | None (fact capture) |
| **2. Evidence Collection** | Recording supporting context (`DEC-13` `OPEN`) | Server timestamps, attempt logs, notes, optional photo/receipt | Server records metadata | CNDP / privacy review (`LEG-07`, `LEG-08`) |
| **3. Financial Liability** | Determining *who legally owes* the shortfall/loss | Undetermined / Awideg / Merchant / Customer / Rider (per contract & law) | **NO — never automatic** | **Mandatory Moroccan legal review (`LEG-01`, `LEG-02`, `LEG-03`)** |
| **4. Dispute Resolution** | Reviewing conflicting Rider/Customer/Merchant claims | Admin case review (`OPEN_PENDING_REVIEW` -> reasoned decision) | **NO — Admin / authorized role** | Documented SLA & appeal path (`DEC-14`) |
| **5. Account / Dispatch Restriction** | Pausing new offers (cash cap or unresolved severe case) | `COD_CAP_EXCEEDED` or safety hold pending review | Configurable operational hold | Contract/policy notice + appeal; distinguish **cap hold** from **punitive suspension** (`DEC-03`) |
| **6. Recovery / Deduction of Money** | Actually collecting or offsetting owed money | Separate bank transfer, cash deposit, or legally vetted adjustment | **NO — strictly prohibited automatically** | **Mandatory Moroccan labor/commercial/tax review (`LEG-03`, `LEG-05`)** |

---

## 4. Scenario-by-Scenario Unresolved Matrix (11 Mandatory Scenarios)

| # | Scenario | Key Questions for Owner | Default Operational Need (Provisional) | Admin Review? | Legal Review Flag |
|---|---|---|---|---|---|
| **S16-1** | **Customer refuses to pay** | Does Rider refuse handover & escalate (`CUSTOMER_REFUSED_OR_DISPUTE`)? What happens to the food (return to Merchant vs. discard)? Does Rider earn a base fee (`DEC-08`)? | Never mark `DELIVERED`; keep `DEC-09` lock until Backend authorizes closure/return; void Customer COD obligation once cancelled. | **Yes** | `LEG-04` (consumer refusal), `LEG-01` (rider compensation) |
| **S16-2** | **Customer pays less (`0 < reported < expected`)** | Block `DELIVERED` until resolved, OR allow `DELIVERED` and open `DISCREPANCY_OPEN`? Who absorbs approved small change rounding vs. material shortage? | Record exact integer `expectedCodCentimes`, `reportedCashCollectedCentimes`, and `shortageCentimes = expected - reported` (`BIGINT`). Never auto-charge Rider. | **Yes** (or rule-gated tolerance TBD) | `LEG-02`, `LEG-03`, `LEG-04` |
| **S16-3** | **Customer pays more (`reported > expected`)** | Treat excess as customer tip (only if Customer confirms?), return change / refund credit, or hold as `OVERAGE_PENDING_REVIEW`? | Record exact `overageCentimes = reported - expected`; **never** silently convert excess COD into Rider tip or platform revenue. | **Yes** | `LEG-04`, `LEG-05` (tax treatment of tip vs. excess cash) |
| **S16-4** | **Rider reports an incorrect amount** | Typo discovered before handover vs. after handover: can Rider file a correction request, and how does Admin verify? | Preserve original entry + revision entry with server timestamp and `actor_id` in `audit_events`. | **Yes** | `LEG-06` (audit integrity) |
| **S16-5** | **Cash lost or stolen after collection** | Required reporting SLA? Is police report / incident report requested? Interim dispatch hold vs. suspension? How is loss allocated (insurance vs. platform vs. contractual terms)? | Freeze automatic deduction; open high-priority Admin incident case (`CASH_LOSS_INCIDENT`). | **Yes (Mandatory, Senior Role)** | **`LEG-01`, `LEG-02`, `LEG-03`** (critical!) |
| **S16-6** | **Order cancelled after `DEC-06` QR pickup** | Before dropoff arrival (cash = `0L`): return food vs. cancel? At dropoff if already paid? Interaction with `DEC-08` cancellation fee? | Backend voids COD obligation (`0L`) via authorized cancellation (`applyServerCancellation()`); never rely on local Rider cancel. | **Conditional** (always if food picked up / dispute) | `LEG-01`, `LEG-04` |
| **S16-7** | **Customer disputes reported collection** | Customer claims they paid full `18000L` while Rider reported `0L` or `10000L`. What evidence is reviewed? Does payout freeze only for the *disputed amount* or full payout? | Open `CUSTOMER_DISPUTE` case; freeze only disputed item pending review (avoid unvetted full-earnings freeze without legal basis). | **Yes (Mandatory)** | `LEG-03`, `LEG-04`, `LEG-07` |
| **S16-8** | **Rider disputes expected COD amount** | E.g., app showed `18000L` (`expectedCodCentimes`), Customer invoice/receipt showed `15000L` (promo/menu mismatch). Who corrects the order snapshot? | Preserve immutable `expectedCodSnapshotCentimes` at acceptance; escalate to Admin/Merchant reconciliation — do **not** let Rider edit `expectedCodCentimes`. | **Yes** | `LEG-04`, `LEG-06` |
| **S16-9** | **Maximum cash exposure per Rider (`riderCashCapCentimes`)** | Single global cap vs. city/tier/tenure-based cap? Soft warning threshold (e.g., 75–80%) vs. hard dispatch pause at 100%? Include pending/disputed cash in exposure? | Configurable server integer (`BIGINT`, centimes) — no hardcoded APK constant. Show `"Cash handover required"` banner when paused (`COD_CAP_EXCEEDED`). | No for normal cap pause; **Yes** for override | `LEG-01`, `LEG-02` (operational limits on contractors/workers) |
| **S16-10** | **Accepting new deliveries during unresolved discrepancy** | Differentiate: (a) *minor open discrepancy* below cap, (b) *active cash-cap breach*, (c) *suspected fraud / lost cash incident*. | Separate operational cap hold from punitive suspension; never release an **unresolved active delivery** (`DEC-09` / `DEC-12`). | **Yes** for severe holds / overrides | `LEG-01`, `DEC-03` |
| **S16-11** | **Which cases require Admin review?** | Define explicit trigger matrix: refusal, shortage (`> 0L` or `> tolerance`), overage, loss/theft, Customer/Rider dispute, cancellation post-pickup, repeat discrepancies. | Require maker-checker / dual approval for write-offs or liability determinations above a configured centime threshold (value TBD). | **Yes** | `LEG-06` (financial controls) |

---

## 5. Practical Options, Trade-Offs & Consequences

### Option A — Strict Escalation Gate + Configurable Cash Cap + Zero Automatic Liability
- **Model:** Standard QR/OTP `DELIVERED` requires `reportedCashCollectedCentimes == expectedCodCentimes`. Any refusal, shortage, overage, loss/theft, or dispute routes to Admin review (`exceptional_cases` / `cod_discrepancies`) with **no automatic Rider charge or earnings deduction**. Backend enforces a configurable `riderCashCapCentimes` soft warning + hard dispatch pause (`COD_CAP_EXCEEDED`), keeping exposure separate from punitive suspension. Disputed amounts are isolated from undisputed earnings.
- **Advantages:** Highest fraud/cash-leakage protection; cleanly prevents premature `DELIVERED` on unpaid orders; eliminates illegal/accidental automatic deductions; aligns tightly with `DEC-12` and `DEC-09`.
- **Disadvantages:** Higher Admin review workload for small shortfalls/rounding issues; Riders may wait longer at dropoff if a Customer lacks exact change and no minor-shortfall rule exists.
- **Operational & Technical Consequences:** Adds `cod_discrepancies` + `rider_cash_cap_centimes` server config + `COD_CAP_EXCEEDED` error code + Rider warning/hold banners; requires Admin finance/dispute UI (`EXT-06` / `EXT-07`).

### Option B — Allow Partial/Overage `DELIVERED` + Post-Delivery Discrepancy Ticket + Cash Cap
- **Model:** Riders can complete QR/OTP delivery while reporting `reported != expected` (`0 < reported < expected` or `reported > expected`), auto-creating a `DISCREPANCY_OPEN` ticket while Customer refusal (`0L`) still blocks `DELIVERED`. Liability and recovery remain strictly non-automatic pending Admin review.
- **Advantages:** Faster dropoff completion when Customers are slightly short on cash; reduces `DEC-09` active-delivery lockouts for honest mistakes.
- **Disadvantages:** Higher bad-debt and collusion risk (food handed over without full payment); more complex Customer notifications and post-delivery disputes.
- **Operational & Technical Consequences:** Requires `PARTIAL_REPORTED` / `OVERAGE_REPORTED` statuses in Kotlin/PostgreSQL, Customer receipt alerts, and stricter per-Rider cash-cap monitoring.

### Option C — Tiered Threshold Model (Strict Above Tolerance; Configurable Warning Cap)
- **Model:** Same as Option A for refusal, loss/theft, and disputes, **plus** an explicit owner-defined **non-zero** tolerance threshold (value TBD by Finance, e.g., tiny change-rounding variance) that still logs every centime in `cod_discrepancies` but allows Rider to continue without pausing dispatch while awaiting batch reconciliation.
- **Advantages:** Balances anti-fraud discipline with real-world Moroccan cash/change friction (e.g., lack of 50-centime/1-MAD coins).
- **Disadvantages:** Small variances can accumulate across hundreds of orders if not monitored per-Rider; requires careful tuning by Finance/Operations.
- **Operational & Technical Consequences:** Adds configurable `smallVarianceToleranceCentimes: BIGINT` and aggregate variance alerts in Admin Web (`EXT-07`).

---

## 6. Legal, Employment, Commercial & Consumer-Protection Review Flags

*No proposed option above is certified legally compliant.* Mandatory review items in `gate-01-moroccan-legal-accounting-review-register.md`:
- **`LEG-01`** — Worker vs. independent-contractor classification (controls permissible discipline, cash-cap rules, loss liability, cancellation fees).
- **`LEG-02`** — Legal responsibility & risk-of-loss for collected COD cash (theft, accident, counterfeit notes, courier negligence vs. force majeure).
- **`LEG-03`** — Permissibility and statutory limits of deductions or recovery of shortages from Rider fees/remuneration.
- **`LEG-04`** — Consumer refusal rights, price/expected-COD mismatches, and dispute handling.
- **`LEG-06` & `LEG-07`** — Audit evidence validity, police-report handling, and CNDP privacy/retention compliance.

---

## 7. Recommended Option — `[PROPOSED]`

**`[PROPOSED — NOT APPROVED]`:** **Option A** (strict shortfall/refusal escalation, configurable server-side `riderCashCapCentimes` soft warning + hard dispatch pause, **zero automatic financial liability or deductions**, and isolated handling of disputed items) — with Option C considered later only once real Moroccan cash-rounding data and Finance/Legal review exist.

*Rationale:* Protects both Riders and Awideg from automatic wrongful deductions while preventing uncollected COD leakage and giving Operations clear, auditable Admin escalation triggers.

---

## 8. Explicit Owner Approval Block (Undecided)

> **Do NOT treat any policy, cap amount, or liability rule below as approved until explicitly signed off by the owner (and vetted by qualified Moroccan counsel where flagged).**

| Field | Status / Decision Entry |
|---|---|
| **DEC-16 Overall Status** | `OPEN — AWAITING OWNER APPROVAL & LEGAL REVIEW` |
| **Selected Option (`A` / `B` / `C` / Custom)** | `[ ] UNDECIDED` |
| **Partial Shortfall Blocks `DELIVERED`? (`S16-2`)** | `[ ] UNDECIDED` *(must align with `DEC-15`)* |
| **Overage Handling Rule (`S16-3`: Refund / Escrow / Tip)** | `[ ] UNDECIDED` |
| **Max Cash Exposure Cap (`S16-9`, integer centimes)** | `[ ] UNDECIDED` *(Global / City / Tiered)* |
| **Soft Warning Threshold % (`S16-9`)** | `[ ] UNDECIDED` |
| **Accept Deliveries During Minor Discrepancy? (`S16-10`)** | `[ ] UNDECIDED` |
| **Cash Lost/Stolen Interim Policy (`S16-5`)** | `[ ] UNDECIDED — LEGAL REVIEW REQUIRED` |
| **Cancellation Post-Pickup Rule (`S16-6` / `DEC-08`)** | `[ ] UNDECIDED — LEGAL REVIEW REQUIRED` |
| **Dual-Approval Write-Off Threshold (centimes)** | `[ ] UNDECIDED` |
| **Owner Approver / Legal Counsel Sign-Off / Date** | `________________ / ________________ / ____-__-__` |
