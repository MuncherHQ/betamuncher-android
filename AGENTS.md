# AGENTS.md

## Commands

- **Android free build**: `./gradlew assembleFreeDebug`
- **Android free release**: `./gradlew assembleFreeRelease`
- **Android pro build**: `./gradlew assembleProDebug` (requires premium module)
- **Android pro release**: `./gradlew assembleProRelease` (requires premium module)

## Architecture

This is the **public open-source Android repository** for BetaMuncher.

### Repository Layout

- **This repo** (`betamuncher-android`): Android app with open-core architecture (GPL-3.0-or-later)
- **`../betamuncher-web/`** _(private repo)_: Next.js website + API routes deployed to Vercel
- **`../betamuncher-premium/premium/`** _(private repo)_: Premium Android features (billing, auto-enrollment, wishlist)

### Open-Core Architecture

The Android app uses a multi-module open-core model:

- **`app/`** — Thin application shell (`BetaMuncherApp`, `MainActivity`). Product flavors: `free` (public) and `pro` (Play Store).
- **`core/`** — Android library module with all shared code. Open source under GPL-3.0-or-later.
- **`../betamuncher-premium/premium/`** _(private repo)_ — Premium implementations. Only included in `pro` flavor.

Premium features are gated via `PremiumFeatures` interface (in `core/`). The free build uses `NoOpPremiumFeatures`; the pro build swaps in `PremiumFeaturesImpl` via Hilt module replacement.

### Key Files (`core/` module)

- `premium/PremiumFeatures.kt` — Interface defining premium feature contract
- `premium/NoOpPremiumFeatures.kt` — Free-tier no-op implementation
- `di/PremiumModule.kt` — Hilt module providing NoOp by default
- `di/AppModule.kt` — Hilt DI module (DAOs, OkHttpClient, CookieStore, DeviceIdStore)
- `data/local/` — Room database (version 3)
  - `AppDatabase.kt` — DB definition with MIGRATION_1_2 and MIGRATION_2_3
  - `PreferencesManager.kt` — DataStore preferences (notifications, interval, sort, view mode, in-app enrollment, crash reporting opt-out, analytics opt-out)
  - `dao/` — BetaDao (with hidden filtering, slot-opening queries), WishlistDao, BetaVersionDao
  - `entity/` — BetaStatusEntity, WishlistEntity, BetaVersionEntity
- `data/model/` — BetaStatus, AppWithBeta, SortOption enum
- `data/remote/` — BetaChecker, BetaHtmlParser, BetaEnrollmentService, BackendSyncService, CookieStore, DeviceIdStore
- `data/repository/` — BetaRepository (syncAll, syncWishlist), AppRepository
- `ui/component/` — AppBetaCard, AppBetaGridItem, BetaStatusChip, AddToWishlistDialog
- `ui/navigation/` — Screen routes (Home, Login, Settings, Wishlist, HiddenApps, Changelog), NavGraph
- `ui/screen/` — Home, Login, Settings (with HiddenApps), Wishlist (premium-gated), Changelog — each with ViewModels
- `ui/theme/` — Material 3 Expressive theme (Color, Theme, Type)
- `util/NotificationHelper.kt` — Notifications for new betas, slot openings, wishlist alerts (wishlist gated on premium)
- `util/AnalyticsManager.kt` — Singleton wrapper for Sentry (crash reporting) and PostHog (product analytics). Injectable by both `core/` and `premium/` modules. Respects user opt-out toggles.
- `worker/` — BetaSyncWorker (syncs installed apps + conditionally wishlist), SyncScheduler

### Key Files (`app/` module)

- `BetaMuncherApp.kt` — Hilt application class. Initializes Sentry and PostHog SDKs (skipped when API keys are blank).
- `MainActivity.kt` — Single-activity entry point. Injects `AnalyticsManager` and passes it to NavGraph for screen tracking.
- `build.gradle.kts` — Product flavors (`free`/`pro`), depends on `:core` and optionally `:premium`. Applies Sentry Gradle plugin.

## Deployment

- **Android**: Google Play Store distribution (pro flavor). F-Droid eligible (free flavor).
