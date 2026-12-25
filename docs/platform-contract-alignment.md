# CELER Rider Platform Contract Alignment

The canonical cross-client mapping and current route/RPC wire formats are maintained in the platform repository at `docs/CROSS-CLIENT-DATA-CONTRACT.md`.

Important rules for Rider Android:
- `order_id` and `delivery_id` are distinct server UUIDs; keep both where the server supplies them.
- Money fields are MAD centimes in signed 64-bit integers.
- Direct dispatch RPC JSON currently uses camelCase keys and is decoded by `SupabaseDispatchDtos.kt`. HTTP v1 routes use envelopes such as `{ offers: [...] }` and `{ delivery: ... }`; do not decode them as if they were raw RPC objects.
- One active delivery per rider; only server-issued offers and delivery IDs are authoritative.
- Arrival stage updates are not completion. The customer-provided QR at `ARRIVED_AT_DROPOFF` is primary; six-digit in-app OTP is fallback. Pickup completion is a separate, still-blocked workflow.
- Local Room is a cache and exceptional-delivery outbox. An offline exception cannot transition the server delivery to DELIVERED.
- Rider Android still uses selected direct PostgREST RPCs; migration to the versioned HTTP API is an explicit integration task, not something to imply as completed.

Do not add demo offers or local delivery fixtures to production sources to compensate for the missing authenticated backend E2E environment.
