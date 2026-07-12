# AGENTS.md

## Commands

- **Android free build**: `./gradlew assembleFreeDebug`
- **Android free release**: `./gradlew assembleFreeRelease`
- **Android pro build**: `./gradlew assembleProDebug` (requires premium module)
- **Android pro release**: `./gradlew assembleProRelease` (requires premium module)
- **Unit tests**: `./gradlew :core:testDebugUnitTest`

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
- **`../betamuncher-premium/premium/`** _(private repo)_ — Premium implementations. Only included in `pro` flavor via `proImplementation`.

Premium features are gated via the `PremiumFeatures` interface (in `core/`):

- **`isProBuild`** — `false` on free flavor (hides all Pro UI). `true` on pro flavor (shows wishlist, billing).
- **`isPremium`** — `Flow<Boolean>` subscription state; only meaningful on pro builds with billing.

The free flavor binds `NoOpPremiumFeatures` from `app/src/free/java/.../di/PremiumModule.kt`. The pro flavor replaces it with `PremiumFeaturesImpl` via the premium module's Hilt override.

**Free build UI rule:** Do not show Pro upsell dialogs or wishlist entry points when `!isProBuild`. The wishlist route is omitted from `NavGraph` entirely on free builds.

### Key Files (`core/` module)

- `premium/PremiumFeatures.kt` — Interface (`isProBuild`, `isPremium`, wishlist, billing, batch enroll)
- `premium/NoOpPremiumFeatures.kt` — Free-tier no-op (`isProBuild = false`)
- `di/AppModule.kt` — Hilt DI (Room, OkHttpClient, CookieStore, DeviceIdStore)
- `data/local/` — Room database (version 3)
  - `AppDatabase.kt` — DB with MIGRATION_1_2, MIGRATION_2_3
  - `PreferencesManager.kt` — DataStore (notifications, interval, sort, view mode, in-app enrollment, privacy toggles)
  - `dao/` — BetaDao (`getAllVisible()` for crowdsource), WishlistDao, BetaVersionDao
  - `entity/` — BetaStatusEntity, WishlistEntity, BetaVersionEntity
- `data/model/` — BetaStatus, AppWithBeta, SortOption
- `data/remote/`
  - `BetaChecker.kt` — Play HTTP checks; throws `AuthenticationRequiredException` on redirect/sign-in
  - `BetaHtmlParser.kt` — HTML heuristics + Unicode escape decoding; sign-in vs beta page detection
  - `BetaEnrollmentService.kt` — In-app enroll/leave with CSRF + rate limit
  - `PlayCookieHelper.kt` — Collect/validate Google auth cookies from WebView
  - `PlayHttpConstants.kt` — Shared User-Agent (WebView + OkHttp)
  - `AuthenticationRequiredException.kt` — Session expired; triggers re-login
  - `CookieStore.kt` — Encrypted cookie persistence (`commit()` for sync save)
  - `BackendSyncService.kt` — Crowdsource upload (chunked, HMAC-signed)
  - `DeviceIdStore.kt` — Anonymous device UUID
- `data/repository/` — `BetaRepository` (syncAll, syncWishlist; rechecks `UNKNOWN` cache), `AppRepository` (IO dispatcher)
- `ui/component/` — AppBetaCard, AppBetaGridItem, BetaStatusChip, AddToWishlistDialog
- `ui/navigation/` — Screen routes, `NavGraph` (wishlist route when `proFeaturesEnabled`)
- `ui/screen/` — Home, Login (WebView + cookie capture), Settings, Wishlist, HiddenApps, Changelog + ViewModels
- `ui/theme/` — Material 3 Expressive theme
- `util/NotificationHelper.kt` — New beta, slot opened, wishlist (premium) notifications
- `util/AnalyticsManager.kt` — Sentry + PostHog wrapper (pro only); opt-in via privacy consent
- `worker/` — `BetaSyncWorker`, `SyncScheduler`

### Key Files (`app/` module)

- `BetaMuncherApp.kt` — Hilt app; initializes Sentry/PostHog when keys present; calls `premiumFeatures.initialize()`
- `MainActivity.kt` — Injects `PremiumFeatures`; passes `proFeaturesEnabled = premiumFeatures.isProBuild` to NavGraph
- `src/free/.../di/PremiumModule.kt` — Provides `NoOpPremiumFeatures` (free flavor only)
- `build.gradle.kts` — Flavors `free`/`pro`; `proImplementation(project(":premium"))` when module exists

### Auth & beta check flow

1. **Login** — WebView loads Play beta page; `PlayCookieHelper` collects cookies from play/google/accounts URLs and requires auth tokens (`SID`, `SAPISID`, etc.) before completing login.
2. **WebView User-Agent** — Matches `PlayHttpConstants.USER_AGENT` so OkHttp session checks behave like the WebView.
3. **BetaChecker** — `followRedirects(false)`; 302 or sign-in HTML → clear cookies → `AuthenticationRequiredException` → Home `NeedAuth` → Login.
4. **Parser** — Checks ineligibility ("app not available", "not eligible") **before** open-beta phrases; detects "already a beta tester" as ENROLLED. Does not treat `accounts.google.com` links on authenticated beta pages as sign-in.
5. **Cache** — `BetaRepository` rechecks packages cached as `UNKNOWN` immediately (not subject to 6h TTL).

### Tests (`core/src/test/`)

- `BetaHtmlParserTest` — Status strings, sign-in vs beta page, Unicode escapes, ineligibility
- `BetaCheckerTest` — Auth failures, redirect handling, false-positive sign-in guard
- `BetaEnrollmentServiceTest` — CSRF, rate limit, redirect clears cookies
- `BetaRepositoryTest` — Sync counts, cache skip, UNKNOWN recheck
- `PlayCookieHelperTest` — Auth cookie detection
- `PackageNameValidatorTest`

## Deployment

- **Android**: Google Play Store distribution (pro flavor). F-Droid / sideload (free flavor).
- **Free builds** must not expose Pro UI or dead-end upsell dialogs.
