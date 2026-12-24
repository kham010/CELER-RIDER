# Awideg Rider — Phase R4.0: Data Model, PostgreSQL Mapping & Offline Sync Strategy

> **Document Status:** Phase R4.0 Read-Only Discovery (`[PROPOSED DESIGN]`)  
> **Monetary Convention:** All currency columns across PostgreSQL and Room MUST use integer centimes (`BIGINT` in PostgreSQL, `Long` / `INTEGER` in SQLite/Room, `1 MAD = 100 centimes`).  
> **Portability Requirement:** `[PRELIMINARY APPROVED ARCHITECTURE DIRECTION]` Schema uses standard PostgreSQL 15+ types, partial unique indexes, and transactions compatible with **Supabase Cloud Free** and **Supabase Self-Hosted**.

---

## 1. Existing Rider Persistence Baseline (`[VERIFIED CURRENT IMPLEMENTATION — Room v4 + R4.1.7]`)

### 1.1 Room Database (`awideg_rider_db`, Version `4`, `RiderDatabase.kt`)
Exported schemas exist at `app/schemas/com.example.data.local.RiderDatabase/{1,2,3,4}.json` (v4 `identityHash`: `f98251bfda1abc3b467cf4b0aba900e9`), with tested non-destructive migrations `MIGRATION_1_2`, `MIGRATION_2_3`, and `MIGRATION_3_4` (unchanged in R4.1.7):
1. **`notifications`** (v1): `id` (PK), `title`, `body`, `typeName`, `createdAtMillis`, `isRead`, `orderId?`.
   - Indices: `index_notifications_createdAtMillis`, `index_notifications_isRead`.
2. **`rider_deliveries`** (v2, rebuilt v4): `deliveryId` (PK), `orderNumber`, `stage`, `paymentType`, `expectedCodCentimes` (`INTEGER`), `reportedCashCollectedCentimes` (`INTEGER?`), `codCollectionStatus`, `baseDeliveryFeeCentimes` (`INTEGER`), `tipCentimes` (`INTEGER`), `distanceKm` (`REAL`), `itemCount` (`INTEGER`), `itemSummary`, `deliveryNotes?`, `acceptedAtMillis`, `arrivedAtPickupAtMillis?`, `pickedUpAtMillis?`, `arrivedAtDropoffAtMillis?`, `completedAtMillis?`, `cancelledAtMillis?`, embedded `pickup_{label, address, latitude, longitude, contactName, contactPhone?}`, embedded `dropoff_{label, address, latitude, longitude, contactName, contactPhone?}`.
   - Indices: `index_rider_deliveries_stage`, `index_rider_deliveries_completedAtMillis`, `index_rider_deliveries_acceptedAtMillis`. *(Note: `offerId` and `estimatedDurationMinutes` do **not** exist in `rider_deliveries`; `DeliveryOffer` carries `offerId`, `pickupEtaMinutes`, and `estimatedTripMinutes`.)*
3. **`delivery_verifications`** (v3): `deliveryId` (PK), `orderNumber`, `method`, `status`, `idempotencyKey`, `payloadFingerprint?` (SHA-256 hex for QR only, never raw OTP), `failureReason?`, `remainingOtpAttempts?`, `attemptCount`, `exceptionalReason?`, `exceptionalNote?`, `serverConfirmationId?`, `supportCaseId?`, `requestedAtMillis`, `updatedAtMillis`, `confirmedAtMillis?`.
   - Indices: `index_delivery_verifications_status`, `index_delivery_verifications_updatedAtMillis`.
4. **`exceptional_delivery_outbox`** (v4): `deliveryId` (PK), `orderNumber`, `idempotencyKey`, `reason` (`TEXT`; R4.1.7 added `CONNECTIVITY_UNAVAILABLE` without altering v4 schema), `sanitizedNote?`, `syncStatus` (`PENDING_SYNC` | `SYNCED`), `attemptCount`, `supportCaseId?`, `lastFailureReason?`, `createdAtMillis`, `lastAttemptAtMillis`, `syncedAtMillis?`.
   - Indices: `UNIQUE index_exceptional_delivery_outbox_idempotencyKey`, `index_exceptional_delivery_outbox_syncStatus`, `index_exceptional_delivery_outbox_lastAttemptAtMillis`.

### 1.2 DataStore (`awideg_prefs`, `PreferencesManager.kt`)
- Stores `full_name`, `email`, `phone`, `language` (default `AppLanguage.FR`), `dark_mode` (default `true`), `order_notifications_enabled` (default `true`), `rider_availability` (default `OFFLINE`), `legacy_db_imported` (default `false`).
- Legacy one-time migration (`LegacyDatabaseImporter.kt`) copies non-`PROMO` notifications from `"awideg"` SQLite DB.

---

## 2. Provisional Central PostgreSQL Schema (`[PROPOSED DESIGN]`)

> **Important:** Tables marked `[EXTERNAL APPLICATION DEPENDENCY]` (`orders`, Merchant/Customer profiles) must be co-designed with the Customer, Merchant, and Admin teams before R4.1 migration lock.

### 2.1 Core Rider, Onboarding Application & Identity Tables (`[PROPOSED DESIGN — Reconciled with DEC-01 / DEC-02]`)
- **`rider_applications`** *(Provisional onboarding entity separating applicant workflow from operational `riders`)*:
  - `id UUID PRIMARY KEY`, `auth_user_id UUID UNIQUE NOT NULL`, `phone_e164 TEXT UNIQUE NOT NULL`, `phone_verified_at TIMESTAMPTZ`
  - `full_legal_name TEXT NOT NULL`, `date_of_birth DATE NOT NULL` (`>= 18` check), `residential_address TEXT NOT NULL`, `city TEXT NOT NULL`, `transport_method TEXT NOT NULL`, `profile_photo_key TEXT NOT NULL`
  - `application_status TEXT NOT NULL CHECK (application_status IN ('DRAFT','SUBMITTED','PENDING_REVIEW','APPROVED','REJECTED'))`
  - `rejection_reason TEXT`, `reviewed_by_admin_id UUID`, `reviewed_at TIMESTAMPTZ`, `submitted_at TIMESTAMPTZ`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
- **`rider_application_documents`** *(Provisional restricted KYC/document table; retention/encryption rules `OPEN`)*:
  - `id UUID PRIMARY KEY`, `application_id UUID NOT NULL REFERENCES rider_applications(id)`
  - `doc_type TEXT NOT NULL CHECK (doc_type IN ('CIN','PASSPORT','DRIVING_LICENSE','VEHICLE_REGISTRATION','VEHICLE_INSURANCE','CRIMINAL_RECORD','SELF_EMPLOYED_PROOF','RIB'))` *(conditional documents stored only when applicable)*
  - `storage_object_key TEXT NOT NULL`, `verification_status TEXT NOT NULL CHECK (verification_status IN ('PENDING','APPROVED','REJECTED'))`, `rejection_note TEXT`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
- **`riders`** *(Created/activated on `APPROVED -> ACTIVE` after Admin approval and activation conditions)*:
  - `id UUID PRIMARY KEY`
  - `auth_user_id UUID UNIQUE NOT NULL` (links to JWT `sub` with strictly separated `role = 'rider'` claim)
  - `application_id UUID UNIQUE REFERENCES rider_applications(id)`
  - `full_name TEXT NOT NULL`, `phone_e164 TEXT UNIQUE NOT NULL`, `email TEXT`
  - `account_status TEXT NOT NULL CHECK (account_status IN ('ACTIVE','SUSPENDED','DISABLED'))` *(only `ACTIVE` Riders may go online or receive offers)*
  - `availability TEXT NOT NULL DEFAULT 'OFFLINE' CHECK (availability IN ('OFFLINE','ONLINE_IDLE','ON_DELIVERY'))`
  - `vehicle_type TEXT`, `preferred_language TEXT NOT NULL DEFAULT 'fr' CHECK (preferred_language IN ('fr','en','ar'))`
  - `last_lat DOUBLE PRECISION`, `last_lng DOUBLE PRECISION`, `last_accuracy_m REAL`, `last_location_at TIMESTAMPTZ`
  - `fcm_token TEXT`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
  - **Index:** Partial index on `(availability, last_location_at)` `WHERE account_status = 'ACTIVE' AND availability = 'ONLINE_IDLE'`.

### 2.2 Orders, Offers & Deliveries
- **`orders`** (`[EXTERNAL APPLICATION DEPENDENCY]` — shared with Customer/Merchant):
  - `id UUID PRIMARY KEY`, `order_number TEXT UNIQUE NOT NULL`
  - `customer_id UUID NOT NULL`, `merchant_id UUID NOT NULL`
  - `payment_type TEXT NOT NULL CHECK (payment_type IN ('CASH_ON_DELIVERY','PREPAID'))`
  - `expected_cod_centimes BIGINT NOT NULL CHECK (expected_cod_centimes >= 0)`
  - `order_status TEXT NOT NULL`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
- **`delivery_offers`**:
  - `id UUID PRIMARY KEY`, `order_id UUID NOT NULL REFERENCES orders(id)`
  - `rider_id UUID NOT NULL REFERENCES riders(id)`
  - `status TEXT NOT NULL CHECK (status IN ('PENDING','ACCEPTED','DECLINED','EXPIRED','CANCELLED'))`
  - `base_delivery_fee_centimes BIGINT NOT NULL CHECK (base_delivery_fee_centimes >= 0)`
  - `estimated_tip_centimes BIGINT NOT NULL DEFAULT 0 CHECK (estimated_tip_centimes >= 0)`
  - `expires_at TIMESTAMPTZ NOT NULL`, `responded_at TIMESTAMPTZ`, `decline_reason TEXT`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
  - **Constraint:** Partial unique index `idx_one_pending_offer_per_order ON delivery_offers(order_id) WHERE status = 'PENDING'` (single exclusive pending offer per order at a time).
- **`deliveries`** *(Provisional sketch — final DDL, index names, and locking specs remain `OPEN` until implementation-design review)*:
  - Conceptually represents an active delivery assignment (`deliveryId` server-generated, never client-generated; bound to `order` and its currently assigned `rider`) alongside logically separable **assignment**, **delivery**, and **route** concepts so deferred post-launch batching is not precluded by rigid schema assumptions.
  - **Mandatory Concurrency & Integrity Requirements (`DEC-09` — `APPROVED — INITIAL LAUNCH`):**
    1. Enforce **at most one active delivery per Rider** at the **database/transaction level**.
    2. Prevent concurrent assignment races and ensure assignment + active-delivery reservation are **atomic**.
    3. Duplicate requests must **not** create multiple active assignments.
    4. Every delivery must remain bound to its **currently assigned Rider** throughout pickup (`DEC-06`), transit, and dropoff until authoritative completion (`DEC-10` tech contract `OPEN`) or separately authorized Backend cancellation/reassignment/exceptional termination.
    5. Reassignment must safely release the previous assignment and reserve the new one within an **authorized transaction**.
    6. Preserve an **auditable history** of assignments, acceptance, reassignment, and completion (`audit_events` / assignment history).
    7. Exact SQL DDL, partial unique index names, lock mechanics, and final column layouts remain **`OPEN`** pending implementation-design review.

### 2.3 Verification & Exceptional Escalation Tables (`[PROPOSED DESIGN — SCHEMA NOT FROZEN]`)
> **R4.1.2 / R4.1.4 / R4.1.5 Scope Note:** **Restaurant Pickup QR (`DEC-06`)**, **Customer Delivery QR (`DEC-10` — partially approved)**, and **Customer In-App Delivery OTP Fallback (`DEC-11` — business decision approved)** all require server-generated, unpredictable, single-use, operation-scoped credentials with atomic consumption, idempotent retry tracking, and auditable server timestamps/outcomes (successful and rejected). Customer delivery OTP (`DEC-11`) is **entirely separate** from `DEC-01` SMS login OTP (no SMS is sent; OTP is displayed in-app) and from `DEC-06` restaurant pickup credentials. Do **not** treat the provisional R4.0 column sketch below as final DDL; exact tables/columns, QR token encoding/hashing algorithms, QR TTL, shared QR payload format, and `DEC-11` OTP parameters remain **`OPEN`**.

- **`delivery_proof_secrets` / operation-scoped delivery & pickup credentials** (Server-only; **never readable directly by Rider client**):
  - Conceptually tracks distinct, non-interchangeable credentials per operation (`PICKUP` vs. `DELIVERY` — never reusing a pickup credential for delivery, or delivery QR/OTP for pickup or `DEC-01` auth).
  - **`DEC-10` Customer Delivery QR Binding & Reassignment Rules (Approved):** Bound to the **order** (not relying on a mutable delivery ID) while validating the **currently assigned Rider**; token is >=128-bit unpredictable random data without PII, stored server-side as a secure hash or equivalent protected representation where practical; **reassignment invalidates every previously issued, unconsumed delivery QR credential for that order independently of expiration time** so old and new credentials are never simultaneously valid; controlled **renewal** similarly ensures only one active credential exists for the current Rider assignment.
  - **`DEC-11` In-App Delivery OTP Fallback (Business Decision Approved; Proposed Security Rules):** Displayed inside the Customer app (no SMS) when QR cannot be used; unpredictable server-side generation, single-use, bound to **order**, **`DELIVERY` operation**, **currently assigned Rider**, and current delivery state/validity; invalidated after successful use, protected against replay and cross-order use, and logged with auditable server timestamps/outcomes.
  - **Remaining `OPEN` Technical Details:** Exact table split, QR token encoding & hashing algorithms, QR expiration TTL, shared Customer/Rider QR payload schema (`EXT-02`), and **`DEC-11` OTP technical parameters** (**OTP length & format, expiration duration, max attempts & lockout behavior, regeneration & prior-OTP invalidation rules, and whether QR & OTP may coexist or replace each other**).
- **`delivery_verification_attempts` (plus pickup verification & rejection audit)**:
  - Conceptually records atomic verification & consumption attempts (order/delivery, current Rider, operation type, idempotency key, method `QR` / `OTP`, `VERIFIED` / `REJECTED`, failure reason, server confirmation ID, auditable server timestamps) with idempotency uniqueness so transient or failed network requests never consume the QR or OTP credential or create duplicate completions, while preventing replay, cross-order use, and previous-Rider use.
- **`exceptional_cases` *(Provisional R4.0 sketch — final schema, reason codes, evidence, timeout/retention, and state-transition contracts remain `OPEN` per `DEC-12`)*:**
  - Conceptually stores synchronized exceptional/pending verification events (`order`, `delivery`, currently assigned `rider`, `idempotency_key` preventing duplicate processing, category/reason, optional evidence/notes, pending review / conflict status, auditable server timestamps, and authorized resolution outcome/approver).
  - **Mandatory `DEC-12` 5-State Integrity Rule:**
    1. **Local State:** Rider creates/updates local verification failure (`PENDING_SERVER_ACK`) and/or outbox record (`PENDING_SYNC`) without completing `DELIVERED` or releasing `DEC-09`.
    2. **Pending Sync:** Entry stays queued in `exceptional_delivery_outbox` (`PENDING_SYNC`) across connectivity outages while guarding against duplicate QR/OTP bypass or duplicate outbox creation.
    3. **Backend Ingestion Acknowledgment:** Sync acknowledgment (`ExceptionalOutboxSyncStatus.SYNCED` + `supportCaseId`, `isAwaitingBackendResolution = true`) records receipt into Backend `exceptional_cases` **only** — never `DELIVERED`, never independent completion authorization from local evidence, and never automatic Rider release.
    4. **Authoritative Backend Resolution:** Admin/Backend evaluates the unresolved case (`EXT-06` / `DEC-14` `OPEN`); Rider currently lacks push/sync reception of this outcome.
    5. **Final Delivery Completion / Closure:** Only authoritative terminal settlement (`DELIVERED`, `CANCELLED`, or separately authorized Rider release) pushed/synced from Backend transitions the order and releases the Rider's `DEC-09` active-delivery restriction.

### 2.4 Financial Ledger, COD Settlement, Telemetry & Audit
- **`cod_ledger_entries`** (`id`, `rider_id`, `delivery_id`, `entry_type`, `amount_centimes BIGINT`, `settlement_batch_id?`, `created_at`).
- **`rider_earnings_ledger`** (`id`, `rider_id`, `delivery_id?`, `entry_type`, `amount_centimes BIGINT`, `payout_batch_id?`, `created_at`).
- **`payout_batches`** (`id`, `rider_id`, `period_start`, `period_end`, `gross_earnings_centimes BIGINT`, `deductions_centimes BIGINT`, `net_payout_centimes BIGINT`, `status`, `paid_at`).
- **`rider_locations`** (`id`, `rider_id`, `delivery_id?`, `lat`, `lng`, `accuracy_m`, `speed_mps`, `heading_deg`, `recorded_at`, `ingested_at`).
- **`audit_events`** (`id`, `actor_type`, `actor_id`, `entity_type`, `entity_id`, `action`, `payload JSONB`, `created_at`) — append-only compliance/dispute log.

### 2.5 Supabase Cloud -> Self-Hosted Portability Rules
- Rider client communicates exclusively via `/v1/rider/...` REST endpoints (no direct client PostgREST writes to `deliveries`, `delivery_proof_secrets`, `cod_ledger_entries`, or `rider_earnings_ledger`).
- Enable Row Level Security (RLS) on all tables in PostgreSQL as defense-in-depth (`auth.uid()` scoped read policies if ever exposed; write-deny for `anon`/`authenticated` direct table roles where server RPC/service handles business logic).
- Avoid proprietary edge-only features that cannot run identically in standard PostgreSQL + self-hosted Supabase containers.

---

## 3. Room v4 -> Backend Mapping & Planned v5 Evolution (`[PROPOSED DESIGN]`)

| Local Room / DataStore | Current Purpose (R3.7) | Target Backend Role (R4.1+) | Planned Additive Room v5 Changes (Do NOT apply in R4.0) |
|---|---|---|---|
| `rider_deliveries` | Authoritative local deliveries (`DELIVERED` / active projection) | **Server mirror** keyed by backend `deliveryId` | Add `offerId: String?`, `orderId: String`, `riderId: String`, `platformConfirmedCodCentimes: Long?`, `codSettlementStatus: String?`, `lastSyncedAtMillis: Long?`, `pendingStageSync: Boolean` |
| `delivery_verifications` | Local proof state + `PENDING_SERVER_ACK` (preserved intact on exceptional report) | **Attempt cache & idempotency tracker** | Add `retryableBeforeServerReceipt: Boolean` or separate `LOCAL_UNSENT` vs `AMBIGUOUS_IN_FLIGHT` state to fix `RISK-01` `PendingAttemptConflict` bug |
| `exceptional_delivery_outbox` | R4.1.7: local `PENDING_SYNC` -> `SYNCED` outbox with `CONNECTIVITY_UNAVAILABLE`, duplicate guard & `RiderViewModel` reconnect retry | **WorkManager-backed durable outbox** (`RISK-06`) | Add `resolutionStatus: String?`, `resolvedAtMillis: Long?` (`supportCaseId` already exists in v4) |
| `notifications` | Seeded / imported local alerts | **Server-synced notification cache** | Add `syncedFromServer: Boolean`, `deepLinkTarget: String?` |
| `awideg_prefs` (DataStore) | Local profile + `rider_availability` | UI prefs (`language`, `dark_mode`, `order_notifications_enabled`) + cached status | Keep auth tokens **OUT** of unencrypted DataStore; store tokens in Android Keystore-backed encrypted storage; bind `cached_rider_id` for user-switch DB isolation |

> **Migration Constraint:** `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`, and exported `1.json`–`4.json` must remain completely intact. Any Room v5 schema change in R4.x must ship with an explicit `MIGRATION_4_5` and Robolectric migration test—never destructive fallback.

---

## 4. Offline-First Sync, `WorkManager` & Conflict Resolution Strategy (`[PROPOSED DESIGN]`)

1. **Source-of-Truth Reconciler on App Launch & Reconnect (`DEC-09` Server Authority):**
   - Server state is strictly **authoritative**; local Room `rider_deliveries` state is **only a synchronized projection**. Local UI changes or offline actions **must not** release the Rider's active-delivery restriction, and cancellation/exceptional termination must never be assumed to release the Rider locally without authoritative Backend confirmation.
   - Fetch authoritative rider and active-delivery state on launch, reconnect, and push wake-up (`GET /v1/rider/me`, `GET /v1/rider/deliveries/active`, `GET /v1/rider/offers/current` — provisional).
   - Only when the server reports an authorized terminal outcome (`DELIVERED`, or authorized `CANCELLED` / `REASSIGNED` after safely releasing the assignment) does the Rider app update/clear its local active delivery projection, update `availability`, and notify the rider.
2. **Idempotent Retry, In-Flight Ambiguity & Offline Exceptional Policy (`DEC-06`, `DEC-09`, `DEC-10`, `DEC-11`, `DEC-12`):**
   - Under `DEC-06` (`APPROVED — INITIAL LAUNCH`), Restaurant Pickup (`ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF`) requires online server verification of the Merchant-displayed pickup QR credential and **must never** complete offline on tap.
   - Under `DEC-10`, `DEC-11`, and **`DEC-12` (`APPROVED — INITIAL LAUNCH` policy)**, online Backend verification remains mandatory for delivery completion: a failed network request **must not** consume the Customer delivery QR or fallback OTP credential or mark the delivery `DELIVERED`.
   - When internet connectivity prevents QR/OTP verification from reaching Backend (`DEC-12`):
     1. **Local State (`PENDING_SERVER_ACK` / `PENDING_SYNC`):** Rider records a local verification failure and/or creates an exceptional event (`exceptional_delivery_outbox` with `CONNECTIVITY_UNAVAILABLE` or another reason), never `DELIVERED`; duplicate outbox writes and QR/OTP bypass attempts are ignored (`DuplicateIgnored`).
     2. **Pending Sync (`PENDING_SYNC`):** Entry remains queued on-device (`RiderViewModel.init` triggers initial-online & offline->online retries in R4.1.7; `WorkManager` durable background sync remains planned for R4.3) while keeping delivery active & blocking new offers (`DEC-09`).
     3. **Backend Ingestion Acknowledgment (`SYNCED` + `supportCaseId`):** On reconnect, Rider submits the pending exceptional event idempotently. `SYNCED` (`isAwaitingBackendResolution = true`) acknowledges **server receipt only**—never automatic `DELIVERED`, never independent authorization from local evidence (customer confirmation, photo, GPS, notes), and never automatic active-delivery release.
     4. **Authoritative Backend Resolution (Server / Admin Review):** Backend/Admin determines the case resolution (`EXT-06` / `DEC-14` `OPEN`); Rider R4.1.7 has no push/sync endpoint yet to pull this decision back to the device.
     5. **Final Delivery Completion / Closure:** Only an explicit, authorized Backend final outcome (`DELIVERED`, `CANCELLED`, or authorized release) synced to Rider transitions `rider_deliveries` and releases the Rider's active-delivery restriction (`DEC-09`).
   - Tag pre-send network failures (`UnknownHostException`, `ConnectException`, offline check) distinctly from post-send read timeouts (`SocketTimeoutException` after write / `HTTP 202`).
   - Only pre-send failures allow safe payload resubmission with the same `Idempotency-Key` (or explicit local cancellation when switching verification mode at dropoff).
   - Post-send timeouts query verification status by `Idempotency-Key` (and handle idempotent retry without creating duplicate pickup or delivery events).
3. **Background Outbox Synchronization (`DEC-12` Sync Scheduling `OPEN`):**
   - R4.1.7 already collects `connectivityObserver.isOnline` in `RiderViewModel.init` to retry pending outbox records on initial online startup and offline -> online transitions. Replace VM-only collection with durable background sync (`WorkManager` `OneTimeWorkRequest` on connected network) in R4.3, keeping retry intervals, backoff, prolonged unresolved-delivery timeouts, and retention rules **`OPEN`** pending `DEC-12` technical design approval.
   - Note explicitly that `ExceptionalOutboxSyncStatus.SYNCED` (State 3: Backend ingestion ack) is distinct from Authoritative Backend Resolution (State 4) and Final Delivery Completion/Closure (State 5), which must be pushed/synced back to Rider before clearing active delivery.
4. **Multi-Account Isolation on Shared Devices:**
   - On logout or `riderId` change, clear local `rider_deliveries`, `delivery_verifications`, `exceptional_delivery_outbox`, and `notifications` (unless pending outbox from the *same* rider still awaits sync—warn before switching accounts if unsynced outbox exists).

---

## R4.1.9 Sync, Security & Schema Addendum (2026-12-19)

- **Room Schema Unchanged:** `awideg_rider_db` remains at **v4** (`app/schemas/com.example.data.local.RiderDatabase/1.json`–`4.json` untouched).
- **Backup & Transport Security (`RISK-04` — `RESOLVED`):** `allowBackup="false"`, `usesCleartextTraffic="false"`, explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions for databases/prefs/DataStore/files, `network_security_config.xml` (`cleartextTrafficPermitted="false"`), and HTTPS-only `SafeHttpBitmapFetcher` with manual redirect validation.
- **Shared Connectivity Source (`RISK-05` — `RESOLVED`):** `RiderServiceProvider.getConnectivityObserver(context)` provides a single process-wide `ConnectivityObserver` handle (`release()` is a no-op) requiring `NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_VALIDATED`, and `!NET_CAPABILITY_CAPTIVE_PORTAL`.
- **Durable Background Outbox Retry (`RISK-06` — `PARTIALLY MITIGATED`):** Added `ExceptionalOutboxSyncWorker` and `WorkManagerExceptionalOutboxSyncScheduler` (WorkManager `2.10.0`) with `NetworkType.CONNECTED`, 30s exponential backoff, `ExistingWorkPolicy.KEEP`, and safe `WorkManager.isInitialized()` guarding. `SYNCED` (State 3) still never implies `DELIVERED`, and State 4/5 Backend resolution pull remains **`BLOCKED`**.
- **Client-Generated `deliveryId` (`RISK-02` — `BLOCKED`):** `LocalRiderDispatchRepository` guards against blank generated IDs and retains injectable `deliveryIdGenerator` pending Backend-issued IDs (`EXT-01`).
