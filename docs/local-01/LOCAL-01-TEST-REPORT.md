# LOCAL-01 — Test Report (`Awideg Rider`)

**Date:** 2026-12-24  
**Command:** `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --console=plain`  
**Build Outcome:** `BUILD SUCCESSFUL in 1m 29s` (33 actionable tasks: 7 executed, 26 up-to-date)  
**Aggregate XML Result (`app/build/test-results/testDebugUnitTest/`):**
- **Test suites:** 53
- **Total tests:** 261
- **Failures:** 0
- **Errors:** 0
- **Skipped:** 0

---

## Key Suites Verified

| Test Suite | Tests | Failures | Errors | Skipped | Coverage Area |
|---|---:|---:|---:|---:|---|
| `Local01HardeningTest` *(NEW)* | 6 | 0 | 0 | 0 | Worker `CancellationException` propagation, `IOException` retry & dedup, `internal` visibility on `applyServerCancellation`, unauthorized local cancel regression, production notification isolation, unwired prod verification rejecting demo creds, demo dispatch stage/COD isolation |
| `DeliveryLifecycleEngineTest` | 8 | 0 | 0 | 0 | Valid/invalid transitions, terminal states, `applyServerCancellation`, single-active rules, centimes preservation |
| `RiskRemediationSecurityAndSyncTest` | 5 | 0 | 0 | 0 | Manifest backup/cleartext flags, HTTPS fetcher, shared connectivity observer, WorkManager unique connected job, outbox worker offline/unwired/synced |
| `DemoModeControllerTest` | 4 | 0 | 0 | 0 | Demo OFF empty offers & unwired gateway, Demo ON 3-min TTL & valid creds, toggling OFF restores unwired gateway |
| `RealDeviceReadinessAuditTest` | 3 | 0 | 0 | 0 | Least-privilege manifest permissions (incl. `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`), external maps fallback, MainActivity navigation & Arabic RTL |
| `RiderDatabaseIsolationAndMigrationTest` | 5 | 0 | 0 | 0 | Fresh DB isolation & legacy `awideg` read-only notification import |
| `RiderDatabaseV2MigrationTest` | 2 | 0 | 0 | 0 | Room migration `1 → 2` |
| `RiderDatabaseV3MigrationTest` | 1 | 0 | 0 | 0 | Room migration `2 → 3` |
| `RiderDatabaseV4MigrationTest` | 1 | 0 | 0 | 0 | Room migration `3 → 4` (REAL MAD → INTEGER centimes + outbox table) |
| `NotificationPersistenceTest` | 4 | 0 | 0 | 0 | Room notification persistence & ordering |
| `NotificationPreferencesTest` | 5 | 0 | 0 | 0 | Notification filter policy & preferences |
| `SupabaseDispatchDtoAndErrorTest` | 5 | 0 | 0 | 0 | Stage 7 DTO parsing & error mapping |
| `SupabaseDispatchFlowsTest` | 6 | 0 | 0 | 0 | Stage 7 server-first accept/stage/reconcile flows |
| `SupabaseOfferSourceTest` | 2 | 0 | 0 | 0 | Stage 7 Realtime + polling offer source |
| `CodSettlementDataTest` | 6 | 0 | 0 | 0 | Stage 9 summary/ledger DTOs, cap math, cursor formatting |
| `CodSettlementUiTest` | 6 | 0 | 0 | 0 | Stage 9 balance card, ledger sheet, blocked banner |
| `CodDepositDataAndFlowTest` | 8 | 0 | 0 | 0 | Stage 10 instructions, validation, upload retry/UUID rules, error mapping |
| `CodDepositUiTest` | 6 | 0 | 0 | 0 | Stage 10 deposit form & claims list UI |

*(Remaining 35 suites covering auth, onboarding, live tracking, QR/OTP parser, COD cash input/reporting, localization FR/EN/AR, AutoMirrored icons, phone actions, network failure, and E2E integration also passed with 0 failures/errors/skips — totaling 53 suites / 261 tests.)*

## Build Verification

| Task | Outcome | Notes |
|---|---|---|
| `:app:tasks --all` | **EXIT 0** | Verified available tasks. |
| `:app:compileDebugKotlin` | **BUILD SUCCESSFUL** | Zero errors. |
| `:app:testDebugUnitTest` | **BUILD SUCCESSFUL** | 53 suites, 261 tests, 0 failures, 0 errors, 0 skipped. |
| `:app:assembleDebug` | **BUILD SUCCESSFUL** | Debug APK built cleanly. |
| `:app:compileReleaseKotlin` | **BUILD SUCCESSFUL** | Minor deprecation/unused-expression warnings only (no errors). |
| `:app:assembleRelease` | **NOT RUN** | Default upload keystore `my-upload-key.jks` and signing env vars (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) are absent in this container. |

## Observed Compiler Warnings (Non-Blocking)
- `app/src/main/java/com/example/data/cod/SupabaseCodDepositGateway.kt:237` — unused `Unit` expression.
- `app/src/main/java/com/example/data/dispatch/SupabaseDispatchGateway.kt:64` — unused `Unit` expression.
- `app/src/main/java/com/example/ui/components/CodCashBalanceCard.kt:720` — deprecated `Icons.Filled.ReceiptLong`.
- `app/src/main/java/com/example/ui/components/QrCodeScannerView.kt:172` — deprecated `ImageAnalysis.Builder.setTargetResolution`.
- `app/src/test/java/com/example/data/location/AndroidRiderLocationProviderTest.kt:78-79` — deprecated `setLastKnownLocation`.
