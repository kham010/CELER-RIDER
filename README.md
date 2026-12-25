# CELER Rider

Native Android application for CELER delivery riders in Morocco. Built with Kotlin, Jetpack Compose, Material 3, Room, and DataStore.

The app covers rider onboarding and account status, delivery offers, a single-active-delivery lifecycle, pickup and customer-dropoff verification, COD reporting, earnings, notifications, location tracking, and an offline exception outbox.

## Local development

**Prerequisites:** Android Studio (stable) and JDK 17 or newer.

1. Open this repository in Android Studio.
2. Allow Gradle to sync dependencies.
3. Run the `app` configuration on an emulator or physical device.

The app supports local development without a backend by using its unwired/local data gateways. When the configured Supabase environment is available, authentication and selected Rider data gateways use the CELER project. This does not mean every workflow is production-ready: live dispatch, location ingestion, delivery proof resolution, COD reconciliation, and backend synchronization must each be verified against their server-side contracts before release.

## Demo Mode

- Demo Mode is off by default and persisted with DataStore.
- Enable it from Profile / Settings.
- Simulated offers and local QR/OTP verification are isolated from production gateways and visibly marked as demo.
- Disabling Demo Mode returns the app to its configured production gateway; it does not fabricate a successful remote delivery.

## Core rules

- One active delivery per rider; no batching.
- Customer dropoff QR is the primary delivery proof. In-app OTP is a fallback.
- Merchant-to-rider pickup QR is a separate flow.
- An offline exception may be queued locally but must not mark a delivery as delivered until the backend verifies it.
- Money is stored as integer MAD centimes (`1 MAD = 100 centimes`).
- French is the default language; English and Arabic (RTL) are supported.
- Preserve the Room database identity, schema versions, and migrations.

## Build

```bash
./gradlew :app:assembleDebug
```

## Tests

```bash
./gradlew :app:testDebugUnitTest
```
