# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Build
./gradlew assembleFreeDebug       # Free debug APK (no premium module required)
./gradlew assembleFreeRelease     # Free release APK
./gradlew assembleProDebug        # Pro debug APK (requires premium module adjacent)
./gradlew assembleProRelease      # Pro release APK

# Test
./gradlew :core:testDebugUnitTest
./gradlew :core:testDebugUnitTest --tests "com.betamuncher.app.data.remote.*"
./gradlew :core:testDebugUnitTest --tests "*.BetaHtmlParserTest"

# Lint
./gradlew lint
```

Requires **JDK 21** (Temurin). Dependencies managed via version catalog at `gradle/libs.versions.toml`.

## Setup

No API keys are required to build. Both Sentry and PostHog skip initialization when keys are blank. To enable analytics/crash reporting locally, add to `local.properties` (gitignored):

```properties
SENTRY_DSN=your_dsn_here
POSTHOG_API_KEY=your_key_here
```

## Architecture

**Public open-source Android repository** for BetaMuncher — an app that finds open Google Play beta programs for installed apps and crowdsources results to [betamuncher.com](https://betamuncher.com).

### Open-Core Module Structure

- **`core/`** — Android library module with all shared code (data, UI, DI, workers, theme). GPL-3.0-or-later.
- **`app/`** — Thin shell (`BetaMuncherApp`, `MainActivity`). Defines `free`/`pro` product flavors.
- **`app/src/free/`** — Free-flavor-only Hilt `PremiumModule` → `NoOpPremiumFeatures`.
- **`../betamuncher-premium/premium/`** _(private repo)_ — Premium features (billing, auto-enrollment, wishlist). Only included in `pro` flavor when cloned adjacent.
- **`../betamuncher-web/`** _(private repo)_ — Next.js website + API routes on Vercel.

### Premium Feature Gating

Premium code is injected via Hilt module replacement:

1. `core/.../premium/PremiumFeatures.kt` — Interface contract
   - **`isProBuild: Boolean`** — Whether this APK is the pro product flavor (controls UI visibility)
   - **`isPremium: Flow<Boolean>`** — Active subscription (pro builds only)
2. `core/.../premium/NoOpPremiumFeatures.kt` — Free binding: `isProBuild = false`, all ops no-op
3. `app/src/free/.../di/PremiumModule.kt` — Hilt module for **free flavor only**
4. Premium repo's `PremiumModuleOverride` + `PremiumFeaturesImpl` — Pro binding; **must set `isProBuild = true`**

**UI rules:**

- When `!isProBuild` (free flavor): hide wishlist top-bar icon, omit wishlist route from `NavGraph`, no Pro upsell dialogs.
- When `isProBuild && !isPremium`: show wishlist icon → navigates to `WishlistScreen` with Pro upsell content.
- When `isProBuild && isPremium`: full wishlist, in-app batch enroll-all, billing.

`MainActivity` passes `proFeaturesEnabled = premiumFeatures.isProBuild` into `BetaMuncherNavGraph`.

### Google Play Auth & Beta Checking

**Login (`LoginScreen` + `PlayCookieHelper`):**

- WebView sign-in at `play.google.com/apps/testing/...`
- On page finish: `PlayCookieHelper.collectPlayCookies()` merges cookies from play.google.com, google.com, accounts.google.com
- Login completes only when `PlayCookieHelper.hasAuthCookies()` (SID, SAPISID, etc.)
- WebView uses `PlayHttpConstants.USER_AGENT` to match OkHttp

**Checking (`BetaChecker` + `BetaHtmlParser`):**

- GET `https://play.google.com/apps/testing/{package}` with stored cookies
- Redirect (302) or sign-in HTML → `cookieStore.clear()` + `AuthenticationRequiredException`
- Sign-in detection is strict: authenticated beta pages that link to `accounts.google.com` must **not** trigger auth failure
- Parse order matters: ineligibility phrases ("app not available", "not eligible") before open-beta phrases ("become a tester")
- `UNKNOWN` results are rechecked on every sync (not cached for 6h)

**Home re-auth:** `HomeViewModel.refresh()` catches `AuthenticationRequiredException` → `HomeUiState.NeedAuth` → `NavGraph` navigates to Login.

### Data Flow

1. **Beta detection**: `BetaChecker.checkBatchDetailed()` scrapes Google Play HTML for each installed app
2. **HTML parsing**: `BetaHtmlParser` detects OPEN/ENROLLED/FULL/NONE/UNKNOWN; decodes `\uXXXX` escapes; extracts version/changelog
3. **Sync transaction**: `BetaRepository.syncAll()` in Room `withTransaction` — fresh DB read inside transaction to prevent stale notification flag overwrites
4. **Slot detection**: Compares current vs previous status for `newOpenCount` and FULL/NONE → OPEN `slotOpenedCount`
5. **Version tracking**: `versionCode` changes → insert into `beta_versions`
6. **Crowdsource upload**: `BackendSyncService` HMAC-signed chunks to `POST /api/sync` with a per-device encrypted signing key; uses `BetaDao.getAllVisible()` (excludes hidden apps)
7. **Notifications**: `BetaSyncWorker` — new opens, slot openings; wishlist alerts only when `isPremium`

### Key Architectural Patterns

**Enrollment protection** (`BetaEnrollmentService`):

- Mutex serializes enroll/leave
- 5-second rate limit → `EnrollmentResult.RateLimited`
- CSRF two-step: fetch page → extract token → POST with `X-CSRFToken`
- Redirect to sign-in → clear cookies → `EnrollmentResult.NoCookies`

**Beta check caching**: 6-hour TTL for known statuses; **always recheck** packages with status `UNKNOWN`.

**Navigation**: Start at Login if no cookies; wishlist composable registered only when `proFeaturesEnabled`.

**HomeViewModel**: `SavedStateHandle` for search/filters; `Channel` for enrollment events; `isProBuild` from `PremiumFeatures`.

**Background sync** (`BetaSyncWorker` + `SyncScheduler`): WorkManager periodic sync; wishlist sync only when premium subscriber.

**Encrypted storage**: `CookieStore` uses `EncryptedSharedPreferences`; saves with `commit()` for immediate availability after login.

### Database

Room database at version 3. Schema exports in `core/schemas/`. Three tables:

- **`beta_status`** — Per-package status, notification tracking, `isHidden`, version fields
- **`wishlist`** — Monitored uninstalled packages (pro feature)
- **`beta_versions`** — Version history with changelog (FK CASCADE)

Migrations: `MIGRATION_1_2`, `MIGRATION_2_3`.

### Analytics

`AnalyticsManager` (in `core`) is an **SDK-free interface**, bound per flavor so the free/F-Droid APK never links Sentry or PostHog:

- **Free flavor** → `NoOpAnalyticsManager` (core), bound by `app/src/free/.../di/AnalyticsModule.kt`. No analytics dependency on the classpath.
- **Pro flavor** → `RealAnalyticsManager` (`app/src/pro/.../analytics/`), bound by `app/src/pro/.../di/AnalyticsModule.kt`. The only place that references the SDKs; `proImplementation` in `app/build.gradle.kts` supplies them.
- `BetaMuncherApp` calls `analyticsManager.initialize()` and pushes consent via `setConsent(crashReporting, analytics)` — telemetry is gated on `PRIVACY_CONSENT_COMPLETED` and starts opted-out.
- **Sentry** — Crash reporting (pro only); `beforeSend` respects opt-in crash-reporting flag. **PostHog** — Product analytics (pro only); opt-in via consent. **Crowdsource** — Backend sync (free & pro); opt-in via first-run dialog + Settings, default off.
- Blank `BuildConfig` keys (`SENTRY_DSN`, `POSTHOG_API_KEY` in `core`) → no SDK init (safe for OSS builds).

## Preferences

- **Android UI**: Prefer Material 3 Expressive components when available.
- **Free flavor**: Never show Pro-only UI or dead-end upsell dialogs.

## Commit Convention

Conventional commits:

- Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- Subject: lowercase, no period, max 72 chars
- Example: `fix: treat ineligible play pages as full not open`

## Deployment

- **Android**: Google Play Store (pro flavor). F-Droid / sideload (free flavor).
