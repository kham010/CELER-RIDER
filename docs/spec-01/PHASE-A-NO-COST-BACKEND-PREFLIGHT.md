# SPEC-01 Phase A — no-cost backend preflight

**Status:** A1 hard-block migration is present on the implementation branch. A2 is **blocked pending a merchant identity/data-model contract**. This report is based on a read-only inspection of the connected Supabase project schema and GitHub repository.

## Verified current schema gaps

The current public schema contains `orders`, `deliveries`, `riders`, `app_admins`, `order_delivery_proofs`, `verification_attempts`, and `exceptional_cases`. It does not currently expose a merchant table or a merchant membership/role mapping table.

The inspected `orders` columns include pickup/dropoff labels, addresses, coordinates, contact details, status, and creator, but **no `merchant_id`**. Therefore the proposed merchant authorization rule (authenticated merchant staff may issue/revoke QR only for their own merchant's READY order) cannot yet be implemented safely against the present schema.

The Rider/Customer proof table `order_delivery_proofs` stores Customer delivery `qr_token` and `otp_code` in plaintext and has a six-hour default validity. It must remain separate from the new Pickup proof domain; do not reuse it or silently alter its TTL/attempt rules.

The existing `verification_attempts` table is associated with current delivery verification and is not sufficient as-is to represent Pickup QR/OTP idempotency, token lifecycle, merchant ownership, and operation-specific fingerprints without an explicit contract.

## Required decisions/contracts before A2 SQL

1. Identify the authoritative Merchant identity source: table, auth user mapping, membership model, and status/permissions.
2. Define how an order is linked to exactly one merchant (and how multi-merchant orders are represented if applicable).
3. Confirm the exact order READY transition and who may perform it.
4. Define Admin override/revocation permissions and audit actor fields.
5. Confirm whether pickup token/OTP issuance is per order or per delivery, and behavior when a delivery is reassigned.
6. Define a production-safe OTP secret/HMAC key management mechanism; never store plaintext OTP or expose the HMAC secret to SQL callers.
7. Define the expected PostgREST error envelope and rate-limit storage/locking strategy.

## No-cost validation path

- Keep migrations and pgTAP regression tests version-controlled in GitHub.
- Use a local Supabase CLI/Postgres environment if available, or an isolated temporary PostgreSQL environment with the required Supabase auth roles/functions/extensions.
- Do not use a paid Supabase database branch.
- Do not run A2 DDL against the connected production project until the migration and security tests pass in isolation and the merchant model is verified.

## Scope protection

- No Customer Delivery QR/OTP changes.
- No Room v4/schema changes.
- Preserve DEC-09 single-active-delivery constraint and DEC-10/DEC-11 separation.
- Do not claim Merchant PWA work: its source repository is not present in this GitHub repository.
