# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **This is the single authoritative guide to the code for this repo.** `AGENTS.md` points to this
> file; do not duplicate content there. The one thing `AGENTS.md` holds is the
> [working agreement for agents](AGENTS.md#agents) (issues, branches, draft PRs, status comments,
> disclosure, merging, commit hook). Read and follow it before you start work.

Architectural decisions and their rationale live in [`docs/adr/`](docs/adr/README.md). This file
describes *how the code works today*; the ADRs record *why it was built that way* and what each
choice forbids. Read the relevant ADR before changing sync, login, enrollment, storage, or the
flavor split — several constants in those areas are coupled across files.

## Commands

```bash
# Build
./gradlew assembleFdroidDebug     # F-Droid debug APK
./gradlew assembleFdroidRelease   # F-Droid release APK
./gradlew assemblePlayDebug       # Play debug APK
./gradlew assemblePlayRelease     # Play release APK

# The F-Droid flavor must link no analytics SDK and no Play Billing. Enforced, not assumed:
./gradlew :app:verifyFdroidFlavorIsClean

# Test
./gradlew :core:testDebugUnitTest
./gradlew :core:testDebugUnitTest --tests "com.betamuncher.app.data.remote.*"
./gradlew :core:testDebugUnitTest --tests "*.BetaHtmlParserTest"
./gradlew :app:testFdroidDebugUnitTest :app:testPlayDebugUnitTest   # flavor-only sources

# Lint and static analysis (detekt + ktlint against positional baselines)
./gradlew lint
./gradlew staticAnalysis
```

`staticAnalysis` is **blocking** in `build.yml`, and `release.yml` runs it together with both
flavors' `:app` unit tests before assembling the release APK. Fix new findings in the code; do not
grow the baselines or reinstate `continue-on-error`.

Requires **JDK 21** (Temurin) to run Gradle — this is what CI uses. The modules themselves compile
to **Java 17** bytecode (`sourceCompatibility`/`targetCompatibility`/`jvmTarget` = 17), so do not
"fix" those to 21. Dependencies managed via version catalog at `gradle/libs.versions.toml`.

Core unit tests live in `core/src/test/` and run on the JVM with Robolectric. Play Billing
regression tests live in `app/src/testPlay/` (`:app:testPlayDebugUnitTest`). Compose
instrumentation tests live in `app/src/androidTest/`.

## Setup

No API keys are required to build. Both Sentry and PostHog skip initialization when keys are blank. To enable analytics/crash reporting locally, add to `local.properties` (gitignored):

```properties
SENTRY_DSN=your_dsn_here
POSTHOG_API_KEY=your_key_here
```

## Architecture

**Public open-source Android repository** for BetaMuncher — an app that finds open Google Play beta programs for installed apps and crowdsources results to [betamuncher.com](https://betamuncher.com).

### Module Structure

- **`core/`** — Android library module with **every feature** (data, UI, DI, workers, theme).
  GPL-3.0-or-later, like the whole repository.
- **`app/`** — Thin shell (`BetaMuncherApp`, `MainActivity`). Defines `fdroid`/`play` product flavors.
- **`app/src/fdroid/`** — F-Droid-only Hilt modules binding `NoOpAnalyticsManager` and
  `ExternalLinksDonationManager`, plus `DonationLinks` (the funding URLs, F-Droid only).
- **`app/src/play/`** — Play-only Hilt modules plus `RealAnalyticsManager` and `PlayDonationManager`.
- **`../betamuncher-web/`** _(private repo)_ — Next.js website + API routes on Vercel.

### No Paid Tier — Flavors Are Distribution Channels

**There is no premium tier, no `PremiumFeatures` interface, no `isPremium`, and no `isProBuild`.**
Every feature ships in every build. This is [ADR-0012](docs/adr/0012-retire-the-paywall.md),
superseding ADR-0001; the private `:premium` module is gone.

The `channel` flavor dimension distinguishes **which third-party SDKs the build links** and, under
[ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md), what store policy lets it show — never
features:

| | `fdroid` | `play` |
| --- | --- | --- |
| Features | All | All |
| Sentry / PostHog | Not on classpath | Opt-in, off by default |
| Play Billing (tip jar) | Not on classpath | Yes |
| Play Integrity (upload attestation) | Not on classpath | Off until `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` is set |
| External funding links | Yes | No (Play Payments policy) |

**Rules:**

- Never gate a feature on build flavor, payment, or subscription. If you find yourself adding a
  boolean to hide a feature from one flavor, that is the mistake ADR-0012 exists to prevent.
- The flavor axis is for SDK linkage and store-policy content only. Anything that links Sentry,
  PostHog, Play Billing, or Play Integrity belongs in `app/src/play/`, never in `core/`.
- `:app:verifyFdroidFlavorIsClean` walks the resolved `fdroidRelease` runtime graph and fails on
  `io.sentry`, `com.posthog`, `com.android.billingclient`, `com.google.android.play`, or
  `com.google.android.gms` — including transitive arrivals. It runs in CI before the APKs are
  trusted.

### Donations

Voluntary, and they unlock nothing. Same Hilt module-replacement pattern as `AnalyticsManager`:

1. `core/.../donation/DonationManager.kt` — SDK-free interface (`tiers`, `externalLinks`,
   `messages`, `donate`) plus the `DonationLink` model. Carries no URLs and no channel flag.
2. `core/.../donation/ExternalLinksDonationManager.kt` — F-Droid binding: serves the funding links,
   no tip tiers. Named for what it does; it is a no-op for *tipping* only.
3. `app/src/fdroid/.../donation/DonationLinks.kt` — the GitHub Sponsors / Ko-fi URLs, **F-Droid
   source set only**.
4. `app/src/play/.../donation/PlayDonationManager.kt` — Play Billing, **one-time consumable**
   products consumed immediately (a tip is repeatable and confers no entitlement). Outstanding
   purchases are recovered after connection and on Settings revisits; transient consumption
   failures retry with backoff, and success is reported only after confirmed consumption.
   Product ids come from the `DONATION_PRODUCT_IDS` buildConfigField.
   `externalLinks` is `emptyList()`.

**External funding links ship on F-Droid only** ([ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md)).
Play's Payments policy exempts only *tax-exempt* donations, and a developer tip is not one — a
comparable F-Droid+Play app was rejected for linking to a page that merely mentioned Sponsors. The
URLs live in `app/src/fdroid` precisely so the Play variant **cannot compile against them**; do not
move `DonationLinks` into `core/`, and do not add a channel check to work around it. The in-app tip
jar is unaffected — consumables through Play Billing are compliant.

Both `tiers` and `externalLinks` may be empty — an F-Droid build with unfilled placeholders, or a
Play build with unconfigured products — and the Settings support section is then **omitted entirely,
header included**, rather than rendered empty. `DonationLinks.configured()` drops any URL still
holding its `<TODO>` placeholder, so a placeholder cannot ship as a live link.

### Google Play Auth & Beta Checking

**Login (`LoginScreen` + `LoginPageProof` + `LoginUrlPolicy` + `PlayCookieHelper`):**

- The in-app **WebView is the only sign-in surface**. A Chrome Custom Tab used to run first; it was
  removed in ADR-0011 because a Custom Tab writes cookies to the *browser's* jar and
  `PlayCookieHelper` can only read the app's WebView jar, so it could never complete a login.
  **Do not reintroduce a Custom Tab login path** — it cannot work
- Sign-in starts at **`PLAY_VERIFY_URL`** itself (ADR-0015): signed out, Play redirects to Google's web
  sign-in and back. Never use `accounts.google.com/EmbeddedSetup` (a device-setup flow that yields an
  `oauth_token` and no web session, so it hangs) or an OAuth endpoint (refused in WebViews).
  Never point it at `/apps/testing/<pkg>` either: that page renders the copy `BetaHtmlParser` keys
  on and shows a live enroll button during sign-in
- `LoginUrlPolicy` must allow **every** Google country domain: sign-in redirects the main frame through
  the account's own, such as `accounts.google.com.tr`
- On page finish: `PlayCookieHelper.collectPlayCookies()` merges cookies from play.google.com, google.com, accounts.google.com
- Completion is **two-phase**: auth cookies present → navigate once to `PLAY_VERIFY_URL`
  (`play.google.com/store/account?hl=en` — English, because most of `isSignInPage`'s markers are
  English prose) → require `!BetaHtmlParser.isSignInPage(html)` on the rendered DOM. Cookie
  *names* and URL prefixes are both insufficient — Google sets SID-family cookies for
  partial sessions and serves sign-in interstitials at HTTP 200 on the requested URL. Login and
  `BetaChecker` must apply the **same** predicate, or a saved session gets rejected on the next
  check and the user is bounced back to Login forever
- Login completes only on a **confirmed write**: `CookieStore.saveCookies` /
  `SessionRepository.saveSession` return whether the session persisted. A failed write →
  `LoginMode.SAVE_FAILED` (`LoginSaveFailed.kt`) with Retry, which needs no second sign-in, and
  "Start sign-in over". Until the write is confirmed `LoginViewModel` holds the session **in memory
  only** — never `SavedStateHandle`, which would put a live session on disk unencrypted; starting
  over or process death drops it
- The WebView denies file/content access, restricts navigation to Google-owned domains, wipes its
  cookies, cache, history and form data the moment it hands the session over, and is destroyed
  when it leaves composition
- `PlayHttpConstants.USER_AGENT` is the one User-Agent the WebView and OkHttp both present: Chrome's
  reduced mobile format (`Android 10; K`, `Chrome/<major>.0.0.0`), without the `; wv` /
  `Version/4.0` markers of an embedded WebView. The major version is read from the device WebView
  **only on the login path** (`deriveFromLoginWebView`), persisted to plain SharedPreferences
  (`play_http`), and reused by checks and enrollment so they present the UA the session was created
  under; Chrome 140 (`FALLBACK_CHROME_MAJOR`) until a login persists one. `BetaMuncherApp` calls
  `PlayHttpConstants.init(this)`, which only stores the context — no process start loads the
  WebView provider. Login-sensitive: verify a change with a real sign-in on a device

**Checking (`BetaChecker` + `BetaHtmlParser`):**

- Scans what `AppRepository.getInstalledUserApps()` returns: non-system apps **plus** system apps
  with `FLAG_UPDATED_SYSTEM_APP` (Play-updated preinstalls — Gmail, Maps, Chrome), never itself.
  The untouched system image stays out: a paced request each for next to no betas
- GET `https://play.google.com/apps/testing/{package}?hl=en` with stored cookies and
  `Accept-Language` (`BetaHtmlParser.PAGE_LANGUAGE` / `ACCEPT_LANGUAGE`), the URL built with
  `HttpUrl` so the package is one encoded path segment. Every parser phrase is English; a localized
  page parses `UNKNOWN`, which is never cached, so a non-English account would rescan forever
- Only a **parsed 2xx page or a 404 (`NONE`)** may write a status:
  - Redirect to Google sign-in (`PlayRedirects.isSignIn`), a sign-in final URL, or sign-in HTML
    behind an `UNKNOWN` parse → `cookieStore.clear()` + `AuthenticationRequiredException`
  - 429 or a redirect to `/sorry/` → `BetaCheckRateLimitedException`; the batch **stops** and
    keeps what it has, since every further request only deepens the block
  - Any other non-2xx, or a redirect anywhere else or without a `Location` →
    `BetaCheckUnavailableException`; never parsed, so it cannot overwrite a known status
- Sign-in detection is strict: authenticated beta pages that link to `accounts.google.com` must **not** trigger auth failure
- Parse order matters: ineligibility phrases ("app not available", "not eligible") before open-beta phrases ("become a tester")
- Pacing has one definition, `BetaChecker.paceRequests()`: 200–500 ms jitter between consecutive
  requests, chunk boundaries included
- `UNKNOWN` results are rechecked on every sync (not cached for 6h)

**Home re-auth:** `HomeViewModel.refresh()` catches `AuthenticationRequiredException` → `HomeUiState.NeedAuth` → `NavGraph` navigates to Login.
Enrollment/leave results of `NoCookies` use the same re-auth path and stop any active refresh,
other enrollment actions, and remaining enrollment batches, and clear `refreshProgress`. Cancelled
actions cannot publish late results. Busy indicators are cleared even when an action is cancelled.

**Return from a Play page:** every in-app link to a beta page goes through `rememberBetaPageOpener`, which
rechecks that one package on return (`BetaRepository.recheck`, no cache, no `syncMutex`). Do not call
`openBetaEnrollment` directly from a screen: the row would stay stale for up to 6 hours.

### Data Flow

1. **Beta detection**: `BetaChecker.checkBatchDetailed()` scrapes Google Play HTML for each installed app that needs a check, handing results to `onChunk` every `SCAN_CHUNK_SIZE` (25) packages
2. **HTML parsing**: `BetaHtmlParser` detects OPEN/ENROLLED/FULL/NONE/UNKNOWN; decodes `\uXXXX` escapes; extracts version/changelog
3. **Sync transactions**: `BetaRepository.syncAll()` persists **each chunk** in its own Room `withTransaction` (`persistInstalledResults`) — fresh DB read inside the transaction to prevent stale notification flag overwrites, rows whose `checkedAt` moved since the pre-scan snapshot skipped, `checkedAt` stamped with the chunk's own time, counts summed across chunks. Finished chunks survive cancellation and WorkManager's 10-minute stop, and the next run resumes where a stopped one ended. `syncWishlist()` still writes once
4. **Slot detection**: Compares current vs previous status for `newOpenCount` and FULL/NONE → OPEN `slotOpenedCount`
5. **Version tracking**: `versionCode` changes → insert into `beta_versions`
6. **Crowdsource upload**: `BackendSyncService` posts HMAC-signed chunks of ≤500 apps to `POST /api/sync`; uses `BetaDao.getVisibleWithBetas()` — `status IN ('OPEN','ENROLLED','FULL') AND isHidden = 0`, so `NONE`/`UNKNOWN`/hidden apps never leave the device. **Never use `getAllVisible()` here** — it returns the full installed-app inventory. Gated in `BetaSyncWorker` on `PRIVACY_CONSENT_COMPLETED && CROWDSOURCE_ENABLED` (**both default to `false`**) plus `!DemoMode.isActive`
7. **Notifications**: `BetaSyncWorker`, after auto-enroll — betas joined automatically, new opens, slot openings, wishlist alerts; a sign-in reminder when Play rejects the session (all builds)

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
- **Attestation** (`SyncAttestation`, SDK-free in `core`): the Play flavor binds
  `PlayIntegrityAttestation` (standard Play Integrity requests), F-Droid binds `NoSyncAttestation`.
  The first upload after 24 h without an *accepted* attested upload (`SYNC_ATTESTED_AT`) carries
  `X-Play-Integrity`, a token bound to `SyncAttestation.requestHash` = lowercase-hex SHA-256 of the
  same `"$timestamp:$deviceId:$body"` the HMAC signs (vector shared with the web's
  `playIntegrityRequestHash`). It is optional evidence, never a gate: a null token uploads exactly
  as before. The token wait runs under the identity lock, so it is capped at
  `ATTESTATION_TIMEOUT_MS` (10 s). Consent is rechecked twice: after `prepare()` (the slow,
  upload-agnostic step) before `token()` sends Play the upload's digest, and again before the
  upload itself. Play cancelling its own task yields null, never a `CancellationException`. Inert until
  `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` (local.properties) is set; identity rotation clears the
  stamp, which is scoped to the device id it was earned under. Setting the project number is gated
  on a consent-copy update (`docs/release/RELEASING.md`): Google Play becomes a recipient. Server side and rollout: `betamuncher-web/docs/play-integrity.md`.
- `BackendSyncService` is a singleton. A shared mutex serializes each upload chunk with
  device-data deletion and identity rotation. Consent is rechecked under that lock before every
  chunk and signing-key retry. The service rotates both identity stores after successful deletion
  before releasing the lock; the worker must never rotate them separately.
- A durable `DEVICE_DATA_DELETION_PENDING` preference blocks uploads during deletion retries,
  including after restart or re-enabling sharing. It is cleared only after the server confirms
  deletion and both encrypted identity writes persist. Storage failure remains retryable and
  cannot report successful identity retirement.
- `DeviceDataDeletionWorker` gives up after `MAX_ATTEMPTS` or a rejection it cannot retry, which
  would leave uploads blocked for good. `BetaMuncherApp` therefore calls
  `DeviceDataDeletionScheduler.resumeIfPending()` on every start (off the main thread): while the
  flag is set it re-queues the deletion with `KEEP`. Settings shows `PENDING`, or `FAILED` with
  Retry, from `observeStatus()`, which combines the flag with the unique work's `WorkInfo` because
  neither alone is enough.

### Key Architectural Patterns

**Enrollment protection** (`BetaEnrollmentService`):

- The mutex guards **only the rate-limit reservation**, not the network round-trips. Widening it to
  cover the I/O makes a user's manual enroll block behind a background auto-enroll's in-flight
  request (ADR-0008)
- The reservation also admits at most one active action per package. A second enroll/leave for
  that package returns `RateLimited` until the first finishes; other packages can proceed after
  the normal rate-limit window. Cancellation releases the reservation and prevents later POSTs.
- `RATE_LIMIT_MS = 5s` → `EnrollmentResult.RateLimited`. `MIN_ACTION_SPACING_MS` and
  `RATE_LIMIT_RETRY_BACKOFF_MS` are **derived from it** — callers must never hold a second copy
- Two-step: fetch page → find its own join or leave form (`BetaActionForms`) → POST the form's hidden
  fields to its action, which must be exactly this package's `/join` or `/leave` on Play. The page URL and headers are
  pinned to English like `BetaChecker`'s, and the POST and verification GET inherit them
- Only Google sign-in (a `PlayRedirects.isSignIn` redirect or final URL, or a sign-in page) →
  clear cookies → `EnrollmentResult.NoCookies`. Any other redirect on the page or verification GET
  is an `Error` and leaves the session alone
- After POST, only a safe redirect to the same beta page is accepted; a canonical GET must prove
  the resulting enrollment state. `Success(status)` carries that verified status to the repository
  so manual and automatic actions update the local cache immediately.

**Beta check caching** (`BetaRepository.CACHE_MAX_AGE = 6h`): a package is rechecked when its
status is `UNKNOWN` **or** its last check is older than 6 hours. `UNKNOWN` is deliberately not
cached — the condition is `status == UNKNOWN || age > CACHE_MAX_AGE`, applied in both `syncAll()`
and `syncWishlist()`. Hidden installed apps are not checked at all; a hidden row keeps its last
`checkedAt`, so it is stale, and rechecked, as soon as it is unhidden.
`BetaRepository` is a singleton so scans from workers and Home share their mutex. Verified
enrollment writes advance the affected cache timestamps immediately; each scan compares its
original timestamp with the fresh transactional row and skips results superseded by an action.

**Navigation**: Start at Login if no cookies. Every route is registered in all builds. Route
arguments are encoded with `android.net.Uri.encode` (`Screen.Changelog.createRoute`), the exact
inverse of the `Uri.decode` Navigation applies — never `URLEncoder`, whose form encoding writes a
space as `+` and showed "Google+Maps".

**HomeViewModel**: `SavedStateHandle` for search/filters. One-shot snackbars go out on
`messages: Flow<UiMessage>` — a string-resource id plus args, or `UiMessage.Plain` for text that
arrives already worded (a service error). The ViewModel holds no English; the screen resolves text
in the current locale. Scan progress lives in `refreshProgress`, apart from `uiState`: the
full-screen loader shows only while nothing is on screen, otherwise the list stays (scroll, search,
filters) under a progress bar, and a failed rescan with a list on screen is a snackbar, not the
error screen. Every enroll/leave outcome goes through `publishOutcome`: a verified one persists its
status via `recordEnrollmentStatus` and is recorded in `EnrollmentHistoryStore` as `MANUAL`, and
never triggers a rescan — Room updates the row.
`enrollAll` derives its inter-package delay from `BetaEnrollmentService.MIN_ACTION_SPACING_MS` and
retries once on `RateLimited` — never hardcode a second copy of that window (ADR-0008). "Enroll all"
is offered only while in-app enrollment is on, in list and grid views alike; with it off, the
button used to open one Play page per open beta back to back.
In-app enrollment is the default; Settings shows its opposite, "Join and leave in browser". It reads a
page Google can change at any time, so a failed single action is sent as `UiMessage.WithPlayPage`, whose
snackbar button opens the app's Play page. Keep that way out on any new in-app action.

**Background sync** (`BetaSyncWorker` + `SyncScheduler`): WorkManager periodic sync, including
wishlist sync and auto-enroll. This is the **single** auto-enroll path — ADR-0012 deleted the
parallel `AutoEnrollWorker`. `WishlistViewModel.addToWishlist` calls `syncScheduler.runImmediateSync()`
so a newly added app is checked without waiting for the next period.
`AuthenticationRequiredException` is caught on its own: the cookies are already cleared, so the
worker returns `Result.failure()` with no retry (periodic work still runs next period) and posts a
"sign in" reminder once per lost session — `SIGN_IN_REMINDER_POSTED` in DataStore is set only after
Android accepts the post, and the next run whose scans Play accepts clears it and withdraws the
reminder. `SettingsViewModel.logout` cancels the periodic sync before clearing the session, so a
deliberate sign-out never reads as a lost one; `HomeViewModel` schedules it again when Home opens
after the next login.

**Wishlist re-open invariant**: `BetaRepository.doSyncWishlist` clears `notifiedAt` when an item
leaves `OPEN`. `BetaSyncWorker` finds openings with `currentStatus = OPEN AND notifiedAt IS NULL`,
so carrying the stamp forward would mean an `OPEN → FULL → OPEN` item is announced exactly once,
ever. Covered by `BetaRepositoryTest`; do not "simplify" the copy back to an unconditional carry.
Installed apps likewise clear `slotOpenedNotifiedAt` when leaving `OPEN`, allowing repeated
slot-opening alerts. Subsequent `OPEN → OPEN` scans preserve the `FULL`/`NONE` opening marker even
after notification delivery, because auto-enrollment may still be pending. Wishlist writes re-read
membership and flags inside their transaction so an in-flight check cannot resurrect a removed item.

**Notifications and auto-enrollment**: Pending notification queries are independent of the current
sync's discovery counts, since a foreground scan may have discovered the beta first. Auto-enrollment
has its own setting and candidate queries, independent of notification stamps. Failed attempts
remain eligible for later syncs, and enabling auto-enrollment after an alert still finds them.
`AutoEnrollService` retries `RateLimited` once using the service-derived backoff before recording
any success; cancellation during backoff stops that retry.
Auto-enrollment runs **before** any alert is built, and every alert query runs after it; packages
joined in the run are also excluded by name, so a beta is never announced as open by the run that
joined it. Joins get their own "Joined … automatically" notification (ID 1005, `beta_alerts`
channel) with no stamp: a success is never attempted again, and the enrollment history keeps the
record. A failed attempt still gets the normal alerts.
Verified enrollment removes the candidate; manually leaving an installed beta does not mark it
as a new slot opening. A verified enroll or leave (`BetaRepository.recordEnrollmentStatus`) also
counts as the user having seen the beta: it stamps an installed row's empty `notifiedAt`, and a
wishlist entry's when the action leaves it `OPEN`, so the app never announces a beta the user just
acted on. A wishlist entry left in any other status still has its stamp cleared (re-open invariant).
Home's observed and one-shot queries both exclude hidden apps, and an empty
observed list must clear the previous contents.
Hidden installed apps are also excluded from alert and auto-enrollment queues. Notification stamps
are written only when Android accepts a post and the row is still visible and `OPEN`; denied
permission, a blocked channel, or an intervening enrollment must not consume a pending alert.
Android versions before API 33 do not require the `POST_NOTIFICATIONS` runtime permission.
The in-app notifications toggle silences every alert and the reminder, never enrollment. Channel
IDs (`beta_alerts`, `sign_in_reminders`) and notification IDs (1001–1005) are fixed because
Android keys the user's per-channel settings on them; all text, channel names and descriptions are
string/plural resources, and the small icon is the monochrome `ic_notification` vector. The
reminder has its own channel so muting a busy beta-alert channel cannot hide that checking stopped.

**Encrypted storage**: `CookieStore` uses `EncryptedSharedPreferences`; saves with `commit()` for immediate availability after login, and `saveCookies` returns whether the write persisted. The store fails closed (ADR-0004), so `false` is a real outcome callers must act on.

### Database

Room database at version 3 (`core/.../data/local/AppDatabase.kt`). Three tables:

- **`beta_status`** — Per-package status, notification tracking, `isHidden`, version fields
- **`wishlist`** — Monitored uninstalled packages
- **`beta_versions`** — Version history with changelog (FK CASCADE)

Migrations: `MIGRATION_1_2`, `MIGRATION_2_3` — both live in `AppDatabase.kt` and are covered by
`AppDatabaseMigrationTest`. Bumping `version` requires a new `MIGRATION_n_n+1` and a matching test.

Schema exports go to `core/schemas/com.betamuncher.app.data.local.AppDatabase/`. Only `3.json` is
currently checked in — the earlier versions predate schema export being enabled.

### Analytics

`AnalyticsManager` (in `core`) is an **SDK-free interface**, bound per flavor so the F-Droid APK never links Sentry or PostHog:

- **F-Droid flavor** → `NoOpAnalyticsManager` (core), bound by `app/src/fdroid/.../di/AnalyticsModule.kt`. No analytics dependency on the classpath.
- **Play flavor** → `RealAnalyticsManager` (`app/src/play/.../analytics/`), bound by `app/src/play/.../di/AnalyticsModule.kt`. The only place that references the SDKs; `playImplementation` in `app/build.gradle.kts` supplies them.
- `BetaMuncherApp` calls `analyticsManager.initialize()` and pushes consent via `setConsent(crashReporting, analytics)` — telemetry is gated on `PRIVACY_CONSENT_COMPLETED` and starts opted-out.
- **Sentry** — Crash reporting (play only); `beforeSend` respects opt-in crash-reporting flag. **PostHog** — Product analytics (play only); opt-in via consent. **Crowdsource** — Backend sync (both flavors); opt-in via first-run setup + Settings, default off.
- Blank `BuildConfig` keys (`SENTRY_DSN`, `POSTHOG_API_KEY` in `core`) → no SDK init (safe for OSS builds).
- `AnalyticsManager.canReportCrashes` / `canCaptureAnalytics` say whether the build can send each
  kind at all (SDK linked **and** key set). Settings and first-run setup show only the switches
  whose capability is present, and Settings omits the Privacy section when neither is — so F-Droid
  never shows a telemetry switch. `PrivacyConsentViewModel.accept` stores an unavailable opt-in as
  `false`. The web privacy policy describes this behaviour; change both together.
- `capture()` events never carry a package name or any other app identifier. The opt-in promises
  *anonymous* usage data, and package names under a persistent ID would profile the user's apps.
  Tests pin this for Home, the wishlist and auto-enroll; a property naming an app needs a change to
  the consent copy first.

### Key Files

`core/` (package `com.betamuncher.app`):

- `donation/DonationManager.kt` — SDK-free interface + the `DonationLink` model (no URLs — those live in `app/src/fdroid`); `ExternalLinksDonationManager.kt` is the F-Droid binding
- `data/remote/AutoEnrollService.kt` — Unattended enroll + history record; used by `BetaSyncWorker`
- `data/local/EnrollmentHistoryStore.kt` — Capped (50) JSON log of verified in-app enrolls and leaves, manual (`HomeViewModel`) and automatic (`AutoEnrollService`). Records saved without a `source` load as `AUTOMATIC`, their only former writer; an unreadable record is skipped alone
- `data/model/EnrollmentRecord.kt` — `EnrollmentRecord` / `EnrollmentStatus` (`ENROLLED`, `LEFT`) / `EnrollmentSource` (`MANUAL`, `AUTOMATIC`)
- `di/AppModule.kt` — Hilt DI: Room + DAOs, two `OkHttpClient`s (`@Named("play")` / `@Named("backend")`), `CookieStore`, `DeviceIdStore`, `SyncSigningKeyStore`. The backend client's `CertificatePinner` pins **CA root keys only** — ISRG Root YR, ISRG Root X1, and ISRG Root X2 as a backup — verified against the live chain on 2026-10-26. Never pin a leaf or intermediate (Let's Encrypt rotates both, bricking uploads and deletions on every installed copy); if the site changes CA, ship the new root's pin first. See SECURITY.md
- `data/local/AppDatabase.kt` — Room DB + `MIGRATION_1_2`, `MIGRATION_2_3`
- `data/local/PreferencesManager.kt` — DataStore keys (notifications, interval, sort, view mode, in-app enrollment, privacy toggles, plus the bookkeeping flags `DEVICE_DATA_DELETION_PENDING` and `SIGN_IN_REMINDER_POSTED`) and `PreferenceDefaults`, the one copy of the shared defaults (notifications on, 12 h interval) that Settings, Home, `SyncScheduler` and the worker all read
- `data/local/dao/` — `BetaDao` (`getVisibleWithBetas()` for crowdsource; `getAllVisible()` is the wider all-apps query and must not feed the uploader; `removeUninstalled` takes the difference in Kotlin and deletes in `IN` chunks of 500, because API 26–30 SQLite allows 999 bound variables per statement), `WishlistDao`, `BetaVersionDao`
- `data/local/entity/` — `BetaStatusEntity`, `WishlistEntity`, `BetaVersionEntity`
- `data/model/` — `BetaStatus`, `AppWithBeta`, `SortOption` (persisted by name; carries no display text — `HomeTopBar` maps each option to a string resource)
- `data/remote/BetaChecker.kt` — Play HTTP checks in one paced, chunked batch loop; `followRedirects(false)`; `AuthenticationRequiredException` only for sign-in, `BetaCheckUnavailableException` / `BetaCheckRateLimitedException` for everything else that is not an answer; also holds `PlayRedirects`, the redirect-target predicate `BetaEnrollmentService` shares
- `data/remote/BetaHtmlParser.kt` — HTML heuristics + `\uXXXX` decoding; sign-in vs beta page detection; `PAGE_LANGUAGE` / `ACCEPT_LANGUAGE`, the English pin every page it reads is requested with
- `data/remote/BetaEnrollmentService.kt` — In-app enroll/leave with CSRF + rate limit
- `data/remote/PlayCookieHelper.kt` / `PlayHttpConstants.kt` / `CookieStore.kt` — Auth cookie capture, shared User-Agent (derived at login, persisted in `play_http`), encrypted persistence
- `data/remote/BackendSyncService.kt` / `SyncSigningKeyStore.kt` / `DeviceIdStore.kt` — Crowdsource upload, per-device HMAC key, anonymous device UUID
- `data/remote/SyncAttestation.kt` — SDK-free upload attestation interface, `requestHash`, and the F-Droid `NoSyncAttestation`
- `data/repository/` — `BetaRepository` (`syncAll`, `syncWishlist`, cache rules), `AppRepository` (installed-app enumeration on IO: user apps plus updated system apps), `SessionRepository` (login state over `CookieStore`)
- `ui/component/` — `AppBetaCard`, `AppBetaGridItem`, `BetaStatusChip` (owns `BetaStatus.labelRes()`, which Home's status filter chips reuse so a filter and the rows it matches agree; its colours are fixed in `theme/Color.kt`, not dynamic, because wallpaper-derived containers made Open, Enrolled and Full look alike), `AddToWishlistDialog`, `FirstRunSetupScreen` (the one page that explains and asks for everything before sign-in: installed apps, Google sign-in, notifications, data sharing; do not add a prompt elsewhere unless the user starts it), `PrivacyConsentGate` + `PrivacyConsentViewModel` (tri-state `LOADING` / `REQUIRED` / `COMPLETED` over the Hilt-provided DataStore; draws nothing while `LOADING`. Folding `LOADING` into `REQUIRED` flashes the dialog at every cold start; into `COMPLETED` starts the app before the first-run privacy choice), plus the shared building blocks below
- `ui/navigation/` — `Screen` routes, `NavGraph` (all routes registered unconditionally)
- `ui/screen/` — `home/`, `login/`, `settings/` (incl. `HiddenAppsScreen`), `wishlist/`, `changelog/`, `enrollmenthistory/` + ViewModels
- `ui/screen/login/` — `LoginScreen.kt` (the WebView and two-phase completion), `LoginUrlPolicy.kt` (origin allowlist, lenient URL parsing), `LoginPageProof.kt` (`LOGIN_START_URL`, `PLAY_VERIFY_URL`, `PLAY_HOST`, `PAGE_HTML_JS`, `decodeJsStringLiteral`), `LoginSaveFailed.kt` (the save-failure screen)
- `ui/theme/` — Material 3 Expressive theme
- `util/AnalyticsManager.kt` — **SDK-free interface**; `NoOpAnalyticsManager.kt` is the free binding
- `util/NotificationHelper.kt` — both channels, every alert plus the sign-in reminder; returns whether Android accepted the post
- `util/PackageNameValidator.kt` — `isValid`, plus `fromUserInput` / `extractFromPlayUrl`, which reduce a pasted Play store, testing or `market://` link to its package. Input case is never changed: package names are case-sensitive (`com.UCMobile.intl`)
- `util/IconLoadDispatcher.kt`
- `util/PlayStoreUrls.kt` — the play.google.com URLs the **UI** navigates to, plus
  `Context.openBetaEnrollment` / `Context.openPlayStoreListing` (the latter falls back to the web
  listing when `market://` resolves to nothing). Deliberately **not** shared with `BetaChecker` /
  `BetaEnrollmentService`, which build the same testing URL for scraping under ADR rules

### Shared UI Components

Reach for these before hand-rolling a screen; each exists because the same block had been copied
three to six times and had already started to drift.

- `ui/component/DetailScaffold.kt` — every back-stack screen's scaffold. Owns
  `exitUntilCollapsedScrollBehavior()`, the `nestedScroll` modifier and the `LargeTopAppBar` back
  arrow. The behaviour must be threaded through **two** places to work; getting one wrong silently
  stops the title collapsing, which is why callers no longer wire it by hand. Home is not a caller —
  it has no back arrow and its own `HomeTopBar`
- `ui/component/EmptyState.kt` — `EmptyState` (icon + title + message, optional action) over
  `EmptyStateLayout` (the centred shell) and `EmptyStateText` (the title/message pair). Loading and
  error states use the layout with their own lead-in graphic so they stay pixel-aligned with the
  plain empty states
- `ui/component/ListCard.kt` — `CardList` (the list's inset and 8.dp spacing), `ListCard` (the
  surface, with a clickable overload), `CardRow` (the padded row), `AppIdentity` (app name over
  package name, both ellipsized). Rows needing a long-press use the plain `ListCard` overload with
  their own `combinedClickable` — Surface's `onClick` has no long-press counterpart
- `ui/component/AppIcon.kt` — `rememberAppIcon` / `AppIcon`. **Always load icons through this.**
  `getApplicationIcon` is a Binder call and a fast scroll through a few hundred apps will otherwise
  put a few hundred in flight at once; the shared hook is what keeps every caller on
  `IconLoadDispatcher`'s limited-parallelism pool
- `ui/screen/settings/SettingsRow.kt` — `SettingsSwitchRow`, `SettingsNavRow`, `SettingsRow`,
  `SettingsSectionHeader`. Settings rows sit directly on the scaffold background, so each one needs
  a transparent `ListItem` container and an `onSurfaceVariant` leading icon; the wrappers apply both
  so a new row cannot forget and paint a visible block against its neighbours
- `worker/` — `BetaSyncWorker`, `SyncScheduler`; `DeviceDataDeletionWorker.kt` holds the worker,
  `DeviceDataDeletionScheduler` and `DeviceDataDeletionStatus`

`app/`:

- `BetaMuncherApp.kt` — Hilt app; calls `PlayHttpConstants.init(this)`,
  `analyticsManager.initialize()` and, on every start, `DeviceDataDeletionScheduler.resumeIfPending()`
- `MainActivity.kt` — Hosts `BetaMuncherNavGraph`
- `src/fdroid/.../di/AnalyticsModule.kt` — Binds `NoOpAnalyticsManager`; `DonationModule.kt` — Binds `ExternalLinksDonationManager` with `DonationLinks.configured()`
- `src/fdroid/.../donation/DonationLinks.kt` — The funding URLs. F-Droid source set only (ADR-0014)
- `src/play/.../analytics/RealAnalyticsManager.kt` + `src/play/.../donation/PlayDonationManager.kt` — The only places referencing Sentry/PostHog/Play Billing
- `src/play/.../attestation/PlayIntegrityAttestation.kt` — The only place referencing Play Integrity; `di/AttestationModule.kt` in each flavor binds `SyncAttestation`
- `build.gradle.kts` — `fdroid`/`play` flavors; `verifyFdroidFlavorIsClean` guard

### Tests

Core tests under `core/src/test/` (JVM + Robolectric):

- `BetaHtmlParserTest` — status strings, sign-in vs beta page, Unicode escapes, ineligibility
- `BetaCheckerTest` — auth failures, redirect handling, false-positive sign-in guard; 429/403/5xx
  and non-sign-in redirects as unavailable, the rate-limit abort, chunk delivery, pacing across
  chunks, the English request
- `PlayRedirectsTest` — sign-in vs `/sorry/` vs other redirect targets
- `AppRepositoryTest` — user, updated-system, pristine-system and own package, one rule each
- `BetaEnrollmentServiceTest` — CSRF, rate limit, only sign-in redirects clear cookies, rate-limit
  constant coupling
- `LoginOriginAllowlistTest` — origin allowlist, userinfo/apex/suffix host parsing
- `LoginPageProofTest` — `evaluateJavascript` literal decoding; login URLs are neither a beta page
  nor an endpoint Google blocks in WebViews (ADR-0013); the English verify page keeps the host checks
- `LoginViewModelTest` — completes only on a confirmed write, retry without a second sign-in, a
  double handover written once, start-over discarding the held session and late results
- `PlayHttpConstantsTest` — WebView UA parsing, derive-and-persist on the login path, reuse after a
  process restart, fallback, failed derivation keeping the persisted value
- `BetaRepositoryTest` — sync counts, cache skip, `UNKNOWN` recheck, wishlist `notifiedAt` reset,
  chunks kept across cancellation, hidden apps skipped until unhidden
- `BackendSyncServiceTest` — HMAC signing, incl. the shared golden vector
- `AppDatabaseMigrationTest` — Room migrations
- `AutoEnrollServiceTest` — history recording, app-name resolution, failure paths, anonymous event
- `EnrollmentHistoryStoreTest` — persistence, ordering, 50-record cap, corrupt-blob recovery,
  per-record skip, `source` round trip and legacy records as `AUTOMATIC`
- `BetaSyncWorkerTest` — notifications, auto-enroll spacing, wishlist announcements; auto-enroll
  before alerts and the "joined" notification; lost session: no retry, one reminder, re-armed
- `NotificationHelperTest` — Android notification permission, channel settings, and delivery;
  resource wording, the monochrome icon, the separately mutable sign-in channel
- `HomeViewModelTest` — visible cache updates, authentication loss, and action cancellation; list
  kept through refreshes and failed rescans, messages as resources, history recording, no rescan
  after verified actions, no app identifiers in analytics
- `WishlistViewModelTest` — wishlist analytics never name the app
- `PrivacyConsentViewModelTest` — `LOADING` until the store is read, then `REQUIRED`/`COMPLETED`
- `DeviceDataDeletionSchedulerTest` — `KEEP` on repeat requests, resume only while pending, status
  derivation
- `SettingsViewModelTest` — crowdsource deletion prompt, deletion status and retry, logout
  cancelling the periodic sync before clearing the session
- `ScreenTest` — changelog route arguments survive Navigation's `Uri.decode`, through a real
  `NavHostController`
- `BetaDaoTest` (incl. chunked `removeUninstalled`), `BetaStatusParsingTest`,
  `PlayCookieHelperTest`, `PackageNameValidatorTest` (incl. Play link extraction),
  `EncryptedStoreRecoveryTest`, `CookieStoreSessionTest`, `BackendSyncPrivacyTest`,
  `BackendSyncDeviceDeletionTest`, `BackendSyncAttestationTest` (token bound to the signed message,
  once a day, only after an accepted upload, cleared on identity rotation, consent rechecked before
  the digest leaves and before the upload, the wait capped),
  `DeviceDataDeletionWorkerTest`, `ExternalLinksDonationManagerTest`

`PlayDonationManagerTest` under `app/src/testPlay/` covers outstanding-purchase recovery,
consumption retries, duplicate callbacks, and success reporting.

## Preferences

- **Android UI**: Prefer Material 3 Expressive components when available.
- **No feature gating**: Never gate a feature on flavor, payment, or subscription (ADR-0012).

## Commit Convention

Conventional commits:

- Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- Subject: lowercase, no period; the whole header, type and scope included, is max 72 chars
- Example: `fix: treat ineligible play pages as full not open`
- No `wip` type, and no em dash (U+2014) or en dash (U+2013) anywhere in the message
- Enforced by `scripts/check-commit-msg.sh`, run by the local `commit-msg` hook (one-time
  setup in [CONTRIBUTING.md](CONTRIBUTING.md#commit-messages)) and by the `commit-messages` job on every pull request
- Agent commits also carry a `Co-Authored-By` trailer and never skip hooks
  ([AGENTS.md](AGENTS.md#agents))

## Deployment

- **Android**: Google Play Store (`play` flavor). F-Droid / sideload (`fdroid` flavor).
- Release steps (versioning, signing, store uploads, tagging): `docs/release/RELEASING.md`.
- External pull requests are accepted; `CONTRIBUTING.md` holds the workflow and the ground rules
  contributors are held to. Keep it in step with this file when a rule here changes.
