# Awideg Rider

Awideg Rider is a native Android application (Kotlin, Jetpack Compose, Material 3, Room, DataStore) built for delivery riders in Morocco. It manages delivery offers, single-active-delivery lifecycle transitions, pickup/dropoff QR and OTP verification, cash-on-delivery (COD) collection reporting, earnings summaries, notifications, and offline sync queueing.

## Running Locally

**Prerequisites:** Android Studio (latest stable) and JDK 17+.

1. Open the project directory in Android Studio.
2. Allow Gradle to sync dependencies.
3. Run the `app` configuration on an Android emulator or physical device.

No backend server or API keys are required to build and launch the app locally.

## Demo Mode

Because the production backend is not yet wired, **Demo Mode** lets you walk through a complete delivery flow locally without a backend:

- Demo Mode is **off (`false`) by default** and persisted via DataStore (`PreferencesManager`).
- To enable it, open the **Profile / Settings** tab and toggle **Demo Mode** on.
- While active, simulated offers (`SIM-101`, `SIM-102`), local QR/OTP verification, and sample notifications are enabled, and a top banner clearly indicates that Demo Mode is running.
- Turning Demo Mode off stops serving demo offers and falls back to the unwired production gateway.

## Running Tests

Run the full JVM + Robolectric unit and UI test suite with:

```bash
./gradlew :app:testDebugUnitTest
```

## Package Structure

All Kotlin source files live under `app/src/main/java/com/example/`:

- `MainActivity.kt` — App entry point, edge-to-edge host, navigation bar, and top-level wiring.
- `navigation/` — Route definitions (`RiderRoutes`).
- `i18n/` — Localization strings and RTL/LTR language support (EN, FR, AR).
- `util/` — Validation helpers (e.g., phone normalization).
- `data/`
  - `config/` — App configuration such as optional support phone (`SupportConfig`).
  - `demo/` — Demo Mode controller and simulated verification wiring.
  - `local/` — Room database (`awideg_rider_db`), DAOs, entities, legacy importer, and DataStore preferences.
  - `location/` — Android `LocationManager` provider implementation.
  - `mock/` — Demo/fixture templates (`LocalSimulationOffers`, `SharedNotificationFixtures`).
  - `model/` — Shared and rider data models.
  - `network/` — Connectivity monitoring and safe remote image/tile fetching.
  - `repository/` — Repository implementations (`AwidegRepository`, dispatch, verification, earnings).
  - `sync/` — Local outbox queue for future backend synchronization.
- `domain/`
  - `DeliveryLifecycleEngine.kt` — Delivery state transition rules.
  - `EarningsCalculator.kt` — Earnings and COD aggregation logic.
  - `NotificationPreferencesPolicy.kt` — Notification filtering rules.
  - `OfferExpirationEvaluator.kt` — Offer expiration rules.
  - `location/`, `repository/`, `verification/` — Domain contracts and gateways.
- `ui/`
  - `components/` — Reusable Compose components (map, banners, COD input, location permission UI, notifications sheet).
  - `screens/` — Welcome, Home, Deliveries, Delivery Verification, Earnings, and Profile/Settings screens.
  - `theme/` — Material 3 theme, colors, shapes, and typography.
  - `viewmodel/` — `AwidegViewModel` and `RiderViewModel`.
