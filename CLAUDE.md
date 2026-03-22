# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Build
./gradlew assembleFreeDebug       # Build free debug APK
./gradlew assembleFreeRelease     # Build free release APK
./gradlew assembleProDebug        # Build pro debug APK (requires premium module)
./gradlew assembleProRelease      # Build pro release APK (requires premium module)

# Test
./gradlew :core:testDebugUnitTest                        # Run all unit tests
./gradlew :core:testDebugUnitTest --tests "*.BetaHtmlParserTest"  # Run a single test class
./gradlew :core:testDebugUnitTest --tests "*.BetaHtmlParserTest.parse detects open*"  # Single test method

# Lint
./gradlew lint                    # Run Android lint on all modules
```

Requires **JDK 21** (Temurin). Dependencies managed via version catalog at `gradle/libs.versions.toml`.

## Setup

No API keys are required to build. Both Sentry and PostHog skip initialization when keys are blank. To enable analytics/crash reporting locally, add to `local.properties` (gitignored):

```properties
SENTRY_DSN=your_dsn_here
POSTHOG_API_KEY=your_key_here
SYNC_HMAC_SECRET=your_secret_here   # For crowdsource upload signing
```

## Architecture

**Public open-source Android repository** for BetaMuncher — an app that finds open Google Play beta programs for installed apps and crowdsources results to [betamuncher.com](https://betamuncher.com).

### Open-Core Module Structure

- **`core/`** — Android library module with all shared code (data, UI, DI, workers, theme). GPL-3.0-or-later.
- **`app/`** — Thin shell (`BetaMuncherApp`, `MainActivity`). Defines `free`/`pro` product flavors.
- **`../betamuncher-premium/premium/`** _(private repo)_ — Premium features (billing, auto-enrollment, wishlist). Only included in `pro` flavor when cloned adjacent.
- **`../betamuncher-web/`** _(private repo)_ — Next.js website + API routes on Vercel.

### Premium Feature Gating

Premium code is injected via Hilt module replacement:

1. `core/.../premium/PremiumFeatures.kt` — Interface contract for premium capabilities
2. `core/.../premium/NoOpPremiumFeatures.kt` — Free-tier no-op (default binding)
3. `core/.../di/PremiumModule.kt` — Hilt `@Module` providing NoOp in `SingletonComponent`
4. Private repo's `PremiumModuleOverride.kt` — Replaces binding with real implementation in `pro` builds

Hilt's last-installed-wins rule handles the override — no `@Qualifier` changes needed. Premium status is exposed as `Flow<Boolean>` via `PremiumFeatures.isPremium`.

### Data Flow

1. **Beta detection**: `BetaChecker.checkBatchDetailed()` scrapes Google Play HTML for each installed app
2. **HTML parsing**: `BetaHtmlParser` uses regex to detect status (OPEN/ENROLLED/FULL/NONE/UNKNOWN), extract version, versionCode, and changelog
3. **Sync transaction**: `BetaRepository.syncAll()` runs in a Room `withTransaction` block — does a fresh DB read inside the transaction to prevent stale overwrites of notification flags during concurrent background sync
4. **Slot detection**: Inside the transaction, compares current vs previous status to detect new opens (`newOpenCount`) and slot openings (FULL/NONE → OPEN = `slotOpenedCount`)
5. **Version tracking**: When `versionCode` changes, inserts into `beta_versions` table for changelog history
6. **Crowdsource upload**: `BackendSyncService` posts HMAC-signed payloads (`HmacSHA256(timestamp:deviceId:body, secret)`) to `POST /api/sync` with anonymous device UUID
7. **Notifications**: `BetaSyncWorker` triggers notifications for new betas, slot openings, and wishlist alerts (wishlist gated on premium)

### Key Architectural Patterns

**Enrollment protection** (`BetaEnrollmentService`): Three-layer safety for in-app enrollment:
- **Mutex**: `Mutex()` serializes concurrent enrollment/leave operations
- **Rate limit**: 5-second minimum between actions, returns `EnrollmentResult.RateLimited`
- **CSRF**: Two-step flow — fetch beta page → regex-extract CSRF token → submit with `X-CSRFToken` header

**Beta check caching**: `BetaRepository` uses a 6-hour TTL (`CACHE_MAX_AGE`). Only packages that are stale or missing get rechecked during sync.

**Navigation auth gating**: `NavGraph` checks `cookieStore.hasCookies()` to determine start destination (Login vs Home). Enrollment failures with `NoCookies` trigger reauth via `onNeedReauth` callback that navigates to Login with full back-stack clear.

**HomeViewModel state**: Uses `SavedStateHandle` for search query and filter persistence across process death. Enrollment events use a buffered `Channel<EnrollmentEvent>` (survives config changes). Filtered app list uses `by lazy` for recomposition efficiency.

**Background sync** (`BetaSyncWorker` + `SyncScheduler`): WorkManager periodic sync with configurable interval (default 12h, 15min flex). Constraints: network connected + battery not low. Orchestrates three tasks: installed app sync → conditional wishlist sync (premium only) → crowdsource upload (if opted in).

**Encrypted storage**: `CookieStore` uses `EncryptedSharedPreferences` with AES256_GCM (Tink/AndroidX Security) for Google Play session cookies. `DeviceIdStore` uses standard SharedPreferences for the anonymous UUID.

### Database

Room database at version 3. Schema exports in `core/schemas/`. Three tables:

- **`beta_status`** — Per-package beta status with notification tracking (`previousStatus`, `slotOpenedNotifiedAt`), visibility (`isHidden`), and version info
- **`wishlist`** — Monitored uninstalled packages (independent from beta_status, no FK)
- **`beta_versions`** — Version history with changelog (FK to beta_status with CASCADE delete)

Migrations: `MIGRATION_1_2` (notification tracking + wishlist + hidden flag) and `MIGRATION_2_3` (version tracking).

### Analytics

- **Sentry** — Crash reporting. Auto-init disabled in manifest; manual init in `BetaMuncherApp` with `beforeSend` preference check.
- **PostHog** — Product analytics. Respects `ANALYTICS_ENABLED` preference via `optIn()`/`optOut()`.
- **AnalyticsManager** — `@Singleton` Hilt wrapper used by both core and premium modules. Gracefully degrades if SDKs not initialized.

Both configured via `BuildConfig` fields sourced from `local.properties`. Safe for open-source builds (blank keys = no-op).

## Preferences

- **Android UI**: Always prefer Material 3 Expressive components whenever they are available over standard Material 3 components.

## Commit Convention

Uses conventional commits:

- Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- Subject must be lowercase, no period, max 72 chars
- Example: `feat: add beta notification emails`

## Deployment

- **Android**: Google Play Store distribution (pro flavor). F-Droid eligible (free flavor).
