# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **This is the single authoritative agent guide for this repo.** `AGENTS.md` is a pointer to this
> file — do not duplicate content there.

Architectural decisions and their rationale live in [`docs/adr/`](docs/adr/README.md). This file
describes *how the code works today*; the ADRs record *why it was built that way* and what each
choice forbids. Read the relevant ADR before changing sync, login, enrollment, storage, or the
open-core split — several constants in those areas are coupled across files.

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

Requires **JDK 21** (Temurin) to run Gradle — this is what CI uses. The modules themselves compile
to **Java 17** bytecode (`sourceCompatibility`/`targetCompatibility`/`jvmTarget` = 17), so do not
"fix" those to 21. Dependencies managed via version catalog at `gradle/libs.versions.toml`.

All unit tests live in `core/src/test/` and run on the JVM with Robolectric; there is no
`androidTest` source set.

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

- The in-app **WebView is the only sign-in surface**. A Chrome Custom Tab used to run first; it was
  removed in ADR-0011 because a Custom Tab writes cookies to the *browser's* jar and
  `PlayCookieHelper` can only read the app's WebView jar, so it could never complete a login.
  **Do not reintroduce a Custom Tab login path** — it cannot work
- On page finish: `PlayCookieHelper.collectPlayCookies()` merges cookies from play.google.com, google.com, accounts.google.com
- Login completes only when `PlayCookieHelper.hasAuthCookies()` (SID, SAPISID, etc.)
- The WebView sets `PlayHttpConstants.USER_AGENT` to match OkHttp, denies file/content access,
  restricts navigation to Google-owned domains, and is cleared and destroyed once login succeeds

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
6. **Crowdsource upload**: `BackendSyncService` posts HMAC-signed chunks of ≤500 apps to `POST /api/sync`; uses `BetaDao.getVisibleWithBetas()` — `status IN ('OPEN','ENROLLED','FULL') AND isHidden = 0`, so `NONE`/`UNKNOWN`/hidden apps never leave the device. **Never use `getAllVisible()` here** — it returns the full installed-app inventory. Gated in `BetaSyncWorker` on `PRIVACY_CONSENT_COMPLETED && CROWDSOURCE_ENABLED` (**both default to `false`**) plus `!DemoMode.isActive`
7. **Notifications**: `BetaSyncWorker` — new opens, slot openings; wishlist alerts only when `isPremium`

**Sync signing contract** (`BackendSyncService` + `SyncSigningKeyStore`):

- `SyncSigningKeyStore` generates a random **32-byte** secret on first use, stores it Base64-URL
  encoded in `EncryptedSharedPreferences`. There is no shared secret in the APK.
- `signPayload` = lowercase-hex `HMAC-SHA256` over `"$timestamp:$deviceId:$body"`, keyed with the
  **Base64-decoded raw bytes** of that secret — not the Base64 text. Keying with the text is a
  silent 401 on every request and has shipped before.
- Headers: `X-Device-Id`, `X-Timestamp` (epoch ms), `X-Signature`. On a `401` the client retries the
  same request once with `X-Device-Signing-Key` to register the key.
- `core/src/test/resources/sync-hmac-vector.json` is a **cross-repo golden vector**; a byte-identical
  copy lives at `betamuncher-web/src/lib/__fixtures__/sync-hmac-vector.json`. Change both together.
- Full wire contract: `betamuncher-web/docs/sync-protocol.md`.

### Key Architectural Patterns

**Enrollment protection** (`BetaEnrollmentService`):

- Mutex serializes enroll/leave
- 5-second rate limit → `EnrollmentResult.RateLimited`
- CSRF two-step: fetch page → extract token → POST with `X-CSRFToken`
- Redirect to sign-in → clear cookies → `EnrollmentResult.NoCookies`

**Beta check caching** (`BetaRepository.CACHE_MAX_AGE = 6h`): a package is rechecked when its
status is `UNKNOWN` **or** its last check is older than 6 hours. `UNKNOWN` is deliberately not
cached — the condition is `status == UNKNOWN || age > CACHE_MAX_AGE`, applied in both `syncAll()`
and `syncWishlist()`.

**Navigation**: Start at Login if no cookies; wishlist composable registered only when `proFeaturesEnabled`.

**HomeViewModel**: `SavedStateHandle` for search/filters; `Channel` for enrollment events; `isProBuild` from `PremiumFeatures`.

**Background sync** (`BetaSyncWorker` + `SyncScheduler`): WorkManager periodic sync; wishlist sync only when premium subscriber.

**Encrypted storage**: `CookieStore` uses `EncryptedSharedPreferences`; saves with `commit()` for immediate availability after login.

### Database

Room database at version 3 (`core/.../data/local/AppDatabase.kt`). Three tables:

- **`beta_status`** — Per-package status, notification tracking, `isHidden`, version fields
- **`wishlist`** — Monitored uninstalled packages (pro feature)
- **`beta_versions`** — Version history with changelog (FK CASCADE)

Migrations: `MIGRATION_1_2`, `MIGRATION_2_3` — both live in `AppDatabase.kt` and are covered by
`AppDatabaseMigrationTest`. Bumping `version` requires a new `MIGRATION_n_n+1` and a matching test.

Schema exports go to `core/schemas/com.betamuncher.app.data.local.AppDatabase/`. Only `3.json` is
currently checked in — the earlier versions predate schema export being enabled.

### Analytics

`AnalyticsManager` (in `core`) is an **SDK-free interface**, bound per flavor so the free/F-Droid APK never links Sentry or PostHog:

- **Free flavor** → `NoOpAnalyticsManager` (core), bound by `app/src/free/.../di/AnalyticsModule.kt`. No analytics dependency on the classpath.
- **Pro flavor** → `RealAnalyticsManager` (`app/src/pro/.../analytics/`), bound by `app/src/pro/.../di/AnalyticsModule.kt`. The only place that references the SDKs; `proImplementation` in `app/build.gradle.kts` supplies them.
- `BetaMuncherApp` calls `analyticsManager.initialize()` and pushes consent via `setConsent(crashReporting, analytics)` — telemetry is gated on `PRIVACY_CONSENT_COMPLETED` and starts opted-out.
- **Sentry** — Crash reporting (pro only); `beforeSend` respects opt-in crash-reporting flag. **PostHog** — Product analytics (pro only); opt-in via consent. **Crowdsource** — Backend sync (free & pro); opt-in via first-run dialog + Settings, default off.
- Blank `BuildConfig` keys (`SENTRY_DSN`, `POSTHOG_API_KEY` in `core`) → no SDK init (safe for OSS builds).

### Key Files

`core/` (package `com.betamuncher.app`):

- `premium/PremiumFeatures.kt` — Interface (`isProBuild`, `isPremium`, wishlist, billing, batch enroll)
- `premium/NoOpPremiumFeatures.kt` — Free-tier no-op (`isProBuild = false`)
- `di/AppModule.kt` — Hilt DI: Room + DAOs, two `OkHttpClient`s (`@Named("play")` / `@Named("backend")`), `CookieStore`, `DeviceIdStore`, `SyncSigningKeyStore`
- `data/local/AppDatabase.kt` — Room DB + `MIGRATION_1_2`, `MIGRATION_2_3`
- `data/local/PreferencesManager.kt` — DataStore keys (notifications, interval, sort, view mode, in-app enrollment, privacy toggles)
- `data/local/dao/` — `BetaDao` (`getVisibleWithBetas()` for crowdsource; `getAllVisible()` is the wider all-apps query and must not feed the uploader), `WishlistDao`, `BetaVersionDao`
- `data/local/entity/` — `BetaStatusEntity`, `WishlistEntity`, `BetaVersionEntity`
- `data/model/` — `BetaStatus`, `AppWithBeta`, `SortOption`
- `data/remote/BetaChecker.kt` — Play HTTP checks; `followRedirects(false)`; throws `AuthenticationRequiredException` on redirect/sign-in
- `data/remote/BetaHtmlParser.kt` — HTML heuristics + `\uXXXX` decoding; sign-in vs beta page detection
- `data/remote/BetaEnrollmentService.kt` — In-app enroll/leave with CSRF + rate limit
- `data/remote/PlayCookieHelper.kt` / `PlayHttpConstants.kt` / `CookieStore.kt` — Auth cookie capture, shared User-Agent, encrypted persistence
- `data/remote/BackendSyncService.kt` / `SyncSigningKeyStore.kt` / `DeviceIdStore.kt` — Crowdsource upload, per-device HMAC key, anonymous device UUID
- `data/repository/` — `BetaRepository` (`syncAll`, `syncWishlist`, cache rules), `AppRepository` (installed-app enumeration on IO), `SessionRepository` (login state over `CookieStore`)
- `ui/component/` — `AppBetaCard`, `AppBetaGridItem`, `BetaStatusChip`, `AddToWishlistDialog`, `PrivacyConsentDialog`
- `ui/navigation/` — `Screen` routes, `NavGraph` (wishlist route only when `proFeaturesEnabled`)
- `ui/screen/` — `home/`, `login/`, `settings/` (incl. `HiddenAppsScreen`), `wishlist/`, `changelog/`, `enrollmenthistory/` + ViewModels
- `ui/theme/` — Material 3 Expressive theme
- `util/AnalyticsManager.kt` — **SDK-free interface**; `NoOpAnalyticsManager.kt` is the free binding
- `util/NotificationHelper.kt`, `util/PackageNameValidator.kt`, `util/IconLoadDispatcher.kt`
- `worker/` — `BetaSyncWorker`, `SyncScheduler`

`app/`:

- `BetaMuncherApp.kt` — Hilt app; calls `analyticsManager.initialize()` + `premiumFeatures.initialize()`
- `MainActivity.kt` — Injects `PremiumFeatures`; passes `proFeaturesEnabled = premiumFeatures.isProBuild` to `NavGraph`
- `src/free/.../di/PremiumModule.kt` — Binds `NoOpPremiumFeatures` (free flavor only)
- `src/free/.../di/AnalyticsModule.kt` — Binds `NoOpAnalyticsManager` (free flavor only)
- `src/pro/.../analytics/RealAnalyticsManager.kt` + `src/pro/.../di/AnalyticsModule.kt` — Only place referencing Sentry/PostHog
- `build.gradle.kts` — `free`/`pro` flavors; `proImplementation(project(":premium"))` when `:premium` resolves

### Tests

All under `core/src/test/` (JVM + Robolectric):

- `BetaHtmlParserTest` — status strings, sign-in vs beta page, Unicode escapes, ineligibility
- `BetaCheckerTest` — auth failures, redirect handling, false-positive sign-in guard
- `BetaEnrollmentServiceTest` — CSRF, rate limit, redirect clears cookies
- `BetaRepositoryTest` — sync counts, cache skip, `UNKNOWN` recheck
- `BackendSyncServiceTest` — HMAC signing, incl. the shared golden vector
- `AppDatabaseMigrationTest` — Room migrations
- `BetaDaoTest`, `BetaStatusParsingTest`, `PlayCookieHelperTest`, `PackageNameValidatorTest`, `EncryptedStoreRecoveryTest`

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
