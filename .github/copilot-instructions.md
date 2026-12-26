# CELER Rider Copilot Instructions

- Use Kotlin and Jetpack Compose; preserve the current application architecture and module boundaries.
- Keep server state authoritative. Never fabricate offers, deliveries, rider identity, verification results, prices, or timestamps.
- Preserve Room migrations, DataStore, offline queues/outbox, and locally pending exception reports. Never destructively reset user data.
- One active delivery per rider; do not add batching.
- Customer delivery QR is the primary proof at ARRIVED_AT_DROPOFF; in-app OTP is fallback only. Merchant pickup QR is a separate flow.
- An offline exception must never mark a delivery DELIVERED until an authoritative server resolution confirms it.
- Do not add continuous polling; use the established resume/connectivity refresh patterns.
- Keep money as integer MAD centimes and API v1 JSON snake_case. Do not guess unavailable API fields or server URLs.
- Never add demo mode, fake production fixtures, seeded users, or mock runtime data. Test fixtures belong under src/test only.
- Never commit signing keys, keystores, service credentials, or real environment files.
- Inspect existing implementation before editing; avoid duplicate state machines, repositories, and API adapters.
- Run the relevant Gradle build and tests when possible, and report actual results without claiming unrun checks.
