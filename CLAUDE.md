# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Android builds
./gradlew assembleFreeDebug     # Build free debug APK
./gradlew assembleFreeRelease   # Build free release APK
./gradlew assembleProDebug      # Build pro debug APK (requires premium module)
./gradlew assembleProRelease    # Build pro release APK (requires premium module)
```

## Architecture

This is the **public open-source Android repository** for BetaMuncher.

### Repository Layout

- **This repo** (`betamuncher-android`): Android app with open-core architecture (GPL-3.0-or-later)
- **`../betamuncher-web/`** _(private repo)_: Next.js website + API routes deployed to Vercel
- **`../betamuncher-premium/premium/`** _(private repo)_: Premium Android features (billing, auto-enrollment, wishlist)

### Open-Core Architecture

The Android app uses a multi-module open-core architecture:

- **`core/`** — Android library module with all shared code (data, UI, DI, workers, theme). Open source under GPL-3.0-or-later.
- **`app/`** — Thin application shell (`BetaMuncherApp`, `MainActivity`). Defines `free` and `pro` product flavors.
- **`../betamuncher-premium/premium/`** _(private repo)_ — Premium feature implementations (billing, wishlist manager, auto-enrollment). Only included in `pro` flavor when the private repo is cloned adjacent.

The interface pattern:

- `core/.../premium/PremiumFeatures.kt` — Interface defining what premium features do
- `core/.../premium/NoOpPremiumFeatures.kt` — Free-tier no-op implementation (default)
- `core/.../di/PremiumModule.kt` — Hilt module providing NoOp by default
- Private repo's `PremiumModuleOverride.kt` replaces it with real implementation in `pro` builds

### Android Structure

**`app/` module** (thin shell):

- `BetaMuncherApp.kt` — Hilt application class, initializes Sentry + PostHog SDKs
- `MainActivity.kt` — Single-activity entry point, injects AnalyticsManager for screen tracking
- `build.gradle.kts` — Product flavors (`free`/`pro`), depends on `:core` and optionally `:premium`

**`core/` module** (all shared code):

- `premium/PremiumFeatures.kt` — Premium features interface
- `premium/NoOpPremiumFeatures.kt` — Free-tier no-op implementation
- `di/PremiumModule.kt` — Hilt module providing NoOp by default
- `data/local/` — Room database (version 3)
  - `AppDatabase.kt` — Room database definition with MIGRATION_1_2 and MIGRATION_2_3
  - `PreferencesManager.kt` — DataStore preferences (notifications, check interval, crowdsource, sort, view mode, in-app enrollment, crash reporting, analytics)
  - `dao/BetaDao.kt` — DAO for beta status (includes hidden apps filtering, slot-opening queries)
  - `dao/WishlistDao.kt` — DAO for wishlist management
  - `dao/BetaVersionDao.kt` — DAO for version history tracking
  - `entity/BetaStatusEntity.kt` — Beta status entity (status, previousStatus, isHidden, currentVersion, versionCode)
  - `entity/WishlistEntity.kt` — Wishlist entity for monitoring uninstalled packages
  - `entity/BetaVersionEntity.kt` — Version history entity with changelog
- `data/model/` — Data models
  - `BetaStatus.kt` — Enum: OPEN, ENROLLED, FULL, NONE, UNKNOWN
  - `AppWithBeta.kt` — UI model with status and version info
  - `SortOption.kt` — Enum: STATUS, NAME_ASC, NAME_DESC, RECENTLY_CHECKED
- `data/remote/` — Backend sync and beta detection
  - `BackendSyncService.kt` — Backend API communication
  - `BetaChecker.kt` — Beta detection (checkBeta, checkBetaDetailed, checkBatch, checkBatchDetailed)
  - `BetaHtmlParser.kt` — HTML parsing with parse() and parseDetailed() returning BetaInfo (status, version, changelog)
  - `BetaEnrollmentService.kt` — In-app beta enrollment/leave with CSRF, rate limiting, mutex (experimental)
  - `CookieStore.kt` — Encrypted cookie management
  - `DeviceIdStore.kt` — Device UUID storage
- `data/repository/` — BetaRepository (syncAll returns SyncResult, version tracking, wishlist sync), AppRepository
- `ui/component/` — Reusable components
  - `AppBetaCard.kt` — App card with enroll/leave/view buttons, version label, changelog history button, hide context menu, loading state
  - `AppBetaGridItem.kt` — Grid-view card variant
  - `BetaStatusChip.kt` — Status chip with icon (PersonAdd, CheckCircle, Lock, etc.)
  - `AddToWishlistDialog.kt` — Dialog for adding packages to wishlist
- `ui/navigation/` — Navigation (Screen routes incl. Wishlist, HiddenApps, Changelog; NavGraph)
- `ui/screen/` — Compose screens with ViewModels
  - `home/` — HomeScreen (search, filter chips, sort, grid/list toggle, in-app enrollment with confirmation dialogs), HomeViewModel
  - `login/` — LoginScreen
  - `settings/` — SettingsScreen (notifications, interval, crowdsource, hidden apps, in-app enrollment, crash reporting, analytics toggles), SettingsViewModel, HiddenAppsScreen, HiddenAppsViewModel
  - `wishlist/` — WishlistScreen (add/remove packages, auto-monitoring), WishlistViewModel
  - `changelog/` — ChangelogScreen (version history with relative timestamps), ChangelogViewModel
- `ui/theme/` — Material 3 Expressive theme (Color, Theme, Type)
- `di/AppModule.kt` — Hilt DI module (provides DAOs, OkHttpClient, CookieStore, DeviceIdStore)
- `di/PremiumModule.kt` — Hilt DI module providing NoOpPremiumFeatures (replaced in pro builds)
- `util/NotificationHelper.kt` — Notifications for new betas, slot openings, and wishlist alerts (wishlist gated on premium)
- `util/AnalyticsManager.kt` — Singleton wrapper for Sentry (crash reporting) and PostHog (analytics). Hilt-injectable, used by both core and premium modules. Handles opt-out via `PostHog.optIn()`/`optOut()` and Sentry `beforeSend` preference check.
- `worker/` — WorkManager background sync (BetaSyncWorker syncs installed apps + conditionally wishlist, SyncScheduler)

Build configs:

- `core/build.gradle.kts` — Library module (minSdk 26, compileSdk 35)
- `app/build.gradle.kts` — Application module with `free`/`pro` flavors (minSdk 26, targetSdk 35, compileSdk 35)
- `settings.gradle.kts` — Includes `:app`, `:core`, and optionally `:premium` (if private repo exists)

### Design System

- **Theme**: `MaterialExpressiveTheme` with `ExpressiveShapes` and spring-based motion (Compose BOM 2025.12.00, Material3 1.5.0-alpha14)
- **Font**: Google Sans via downloadable fonts API (`ui-text-google-fonts` 1.10.2), full weight range (Normal through Bold)
- **Shapes**: Expressive rounded corners with `*Increased` size tokens (up to 36dp); pill shapes (`RoundedCornerShape(50)`) on buttons/chips
- **Components**: `LoadingIndicator` (shape-morphing), `LargeTopAppBar` with collapsing scroll, `ListItem`, pill `Button`/`OutlinedButton`/`FilterChip`/`FilledTonalButton`, tonal `Surface` containers, `AlertDialog` with Expressive shape tokens, `SnackbarHost`, `CircularProgressIndicator` for inline loading
- **Colors**: Emerald (primary), Cyan (secondary), Amber (tertiary), Slate (neutrals) + dynamic color (Android 12+)
- **Progress**: Determinate `LinearWavyProgressIndicator` with "X of Y apps" counter during scanning; `LoadingIndicator` for indeterminate states

### Database

Room database at version 3 with two migrations:

- **MIGRATION_1_2**: Adds `previousStatus`, `slotOpenedNotifiedAt`, `isHidden` columns to `beta_status`; creates `wishlist` table
- **MIGRATION_2_3**: Adds `currentVersion`, `versionCode` columns to `beta_status`; creates `beta_versions` table with FK and index

### Analytics & Crash Reporting

- **Sentry** (crash reporting, free cloud tier): Auto-captures unhandled exceptions + ANRs. Initialized in `BetaMuncherApp.onCreate()` with `beforeSend` callback that checks `CRASH_REPORTING_ENABLED` preference. Sentry Gradle plugin (v6.0.0) handles ProGuard mapping uploads for release builds. SDK: `io.sentry:sentry-android:8.31.0`.
- **PostHog** (product analytics, free cloud tier): Tracks screen views and key user actions. Initialized in `BetaMuncherApp.onCreate()`, respects `ANALYTICS_ENABLED` preference via `PostHog.optIn()`/`optOut()`. SDK: `com.posthog:posthog-android:3.28.1`.
- **AnalyticsManager** (`core/util/AnalyticsManager.kt`): `@Singleton` Hilt wrapper used by both core and premium modules. Methods: `capture(event, properties)`, `screen(name)`, `addBreadcrumb(message, category)`, `setAnalyticsEnabled(enabled)`.
- **Configuration**: `SENTRY_DSN` and `POSTHOG_API_KEY` are stored as BuildConfig fields sourced from `local.properties` (gitignored). Both SDKs gracefully skip initialization when keys are blank (safe for open-source contributors).
- **Sentry auto-init disabled**: `<meta-data android:name="io.sentry.auto-init" android:value="false" />` in `AndroidManifest.xml` ensures manual init with preference-aware `beforeSend`.

Tracked events:

| Event | Location | Properties |
|---|---|---|
| `sync_completed` | HomeViewModel | `app_count`, `open_count` |
| `background_sync_completed` | BetaSyncWorker | `new_open_count`, `slot_opened_count` |
| `beta_enrolled` | HomeViewModel | `package` |
| `beta_left` | HomeViewModel | `package` |
| `app_hidden` | HomeViewModel | `package` |
| `wishlist_added` | WishlistViewModel | `package` |
| `wishlist_removed` | WishlistViewModel | `package` |
| Screen views | NavGraph | screen name |
| `subscription_state_changed` | BillingManager (premium) | `state` |
| `purchase_flow_launched` | PremiumFeaturesImpl (premium) | — |
| `auto_enroll_completed` | AutoEnrollWorker (premium) | — |
| `batch_enroll_completed` | BatchEnrollService (premium) | `count` |
| `wishlist_check_completed` | WishlistManager (premium) | — |

## Preferences

- **Android UI**: Always prefer Material 3 Expressive components whenever they are available over standard Material 3 components.

## Commit Convention

Uses conventional commits:

- Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- Subject must be lowercase, no period, max 72 chars
- Example: `feat: add beta notification emails`

### Data Flow

1. Android app detects open betas on-device via Google Play scraping
2. App reports results to `POST /api/sync` with anonymous device UUID
3. Backend aggregates reports from all devices into Neon Postgres
4. `/betas` page and `GET /api/betas` show crowdsourced open beta directory

## Deployment

- **Android**: Google Play Store distribution (pro flavor). F-Droid eligible (free flavor).
