# BetaMuncher Android

A free Android app that finds open beta programs for your installed Google Play apps — plus a crowdsourced directory of open betas at [betamuncher.com](https://betamuncher.com).

## Open Source

BetaMuncher is fully open source under GPL-3.0-or-later — all of it, including the privacy-sensitive
parts (login flow, cookie handling, crowdsource upload). **There is no paid tier and no feature is
gated**: wishlist monitoring, auto-enrollment, batch enroll, and enrollment history ship in every
build. See [ADR-0012](docs/adr/0012-retire-the-paywall.md) for why the earlier open-core split was
retired.

Two build flavors exist. They differ in which third-party SDKs they link and, for Play policy, in
whether external funding links ship — **never in features**:

| | `fdroid` (`assembleFdroid*`) | `play` (`assemblePlay*`) |
| --- | --- | --- |
| All app features | Yes | Yes |
| Crash reporting (Sentry) | No — not on the classpath | Opt-in, off by default |
| Usage analytics (PostHog) | No — not on the classpath | Opt-in, off by default |
| In-app tip jar (Play Billing) | No — not on the classpath | Yes |
| External donation links | Yes | No — Play policy, see [ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md) |

The `fdroid` flavor's freedom from trackers and proprietary billing is enforced by the build, not
by convention: `./gradlew :app:verifyFdroidFlavorIsClean` fails if `io.sentry`, `com.posthog`, or
`com.android.billingclient` appears anywhere on its resolved runtime classpath, transitively
included.

## How It Works

BetaMuncher runs on your Android device and uses your own Google Play session to detect which of your installed apps have open beta programs available. You sign in once through Google in an in-app browser; session cookies are stored on-device (encrypted) and used for status checks. Discovered betas can be anonymously reported to the server, building a crowdsourced directory visible to everyone.

Status is determined by scraping Google Play's beta testing HTML (`/apps/testing/{package}`). The parser recognizes open, enrolled, full, none, and unknown states, including messages like "already a beta tester" and "account isn't eligible".

## Features

- **Beta detection** — Open, enrolled, full, none, and unknown for installed apps, including
  preinstalled apps Play has updated (Gmail, Maps, Chrome)
- **Search & filter** — Search by name or package; filter by status
- **Sort** — By status, name (A–Z / Z–A), or recently checked
- **Grid/list view** — Toggle layouts from the top bar
- **One-click enrollment** — Opens the Play beta page in your browser (default)
- **In-app enrollment** — (Experimental, Settings) Enroll or leave a single app without the browser
- **Enroll all** — In-app batch enroll for every open beta, in list and grid views; shown only
  while in-app enrollment is on (Settings)
- **Wishlist** — Monitor betas for apps you have not installed; add one by package name or by
  pasting its Play link
- **Auto-enroll** — When a wishlist/slot opens (Settings, off by default), with a notification
  for each beta it joins
- **Enrollment history** — Record of in-app enrollments and leaves, manual and automatic
- **Slot-opening notifications** — Alert when a full/closed beta opens slots
- **Sign-in reminder** — One notification when Google stops accepting your session, so background
  checks never stop silently
- **App hide list** — Long-press to hide apps from the main list
- **Version changelog** — Track beta version changes per app
- **Configurable scan interval** — 1, 3, 6, 12, or 24 hours
- **Crowdsourced directory** — Opt-in anonymous status sharing

## Project Structure

```
betamuncher-android/        (this repo — public, open source)
├── app/
│   ├── src/main/           — MainActivity, BetaMuncherApp
│   ├── src/fdroid/         — F-Droid Hilt modules (no-op analytics + donations)
│   └── src/play/           — Play Hilt modules, RealAnalyticsManager, PlayDonationManager
├── core/                   — Shared library (data, UI, workers, theme) — all features live here
├── docs/adr/               — Architecture decision records
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts
├── LICENSE                 — GPL-3.0-or-later
├── CLAUDE.md
├── AGENTS.md
├── CONTRIBUTING.md
├── SECURITY.md
└── CODE_OF_CONDUCT.md
```

Architecture decision records are in [`docs/adr/`](docs/adr/README.md).

- **`core/`** — Every feature: data layer, UI, DI, workers. Flavor-agnostic.
- **`app/`** — Application shell plus the two flavor source sets. Product flavors: **`fdroid`**
  (F-Droid / sideload) and **`play`** (Play Store). The flavor dimension is named `channel`
  because it is a distribution channel, not a feature tier.

## Development

> Requires **JDK 21** (Temurin) and an Android SDK. Android Studio with the Kotlin and Compose
> plugins is the easiest setup, but the Gradle tasks below work from the command line too. Modules
> compile to Java 17 bytecode — that is deliberate. See [CONTRIBUTING.md](CONTRIBUTING.md) for a
> full walkthrough.

```bash
# F-Droid build — no analytics SDK, no billing
./gradlew assembleFdroidDebug
./gradlew assembleFdroidRelease

# Play build
./gradlew assemblePlayDebug
./gradlew assemblePlayRelease

# Verify the F-Droid flavor links no tracker or proprietary billing
./gradlew :app:verifyFdroidFlavorIsClean

# Unit tests (JVM + Robolectric): core logic in core/src/test/, Play-only code in app/src/testPlay/
./gradlew :core:testDebugUnitTest
./gradlew :app:testPlayDebugUnitTest

# Static analysis (detekt + ktlint) — blocking in CI
./gradlew staticAnalysis

# Lint
./gradlew lint
```

On Windows, use `.\gradlew.bat` with the same task names.

Output APK (F-Droid debug): `app/build/outputs/apk/fdroid/debug/app-fdroid-debug.apk`

Both flavors build from this repository alone — there is no private module and no token to
configure.

## Play Store release

Use the **play** flavor for Google Play; **fdroid** is for F-Droid and sideloading.

### 1. Create a release keystore (once)

From PowerShell:

```powershell
cd path\to\betamuncher-android
keytool -genkey -v -keystore betamuncher-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias betamuncher
```

Add signing entries to `local.properties` (see `local.properties.example`). The keystore file is
gitignored (`*.jks`).

### 2. Configure the tip jar (optional)

The tip jar is voluntary — it unlocks nothing. In
[Play Console](https://play.google.com/console) → your app → **Monetize** → **In-app products**,
create **one-time (consumable)** products matching `DONATION_PRODUCT_IDS`
(default: `donate_small,donate_medium,donate_large`; override in `local.properties`).

If these products do not exist, the Play support section is omitted entirely (header included) —
the build does not break. External funding links (GitHub Sponsors / Ko-fi) ship on the F-Droid
flavor only; see [ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md).

### 3. Build the App Bundle (AAB)

```powershell
.\gradlew.bat bundlePlayRelease
```

Output: `app\build\outputs\bundle\playRelease\app-play-release.aab`

For a local test APK instead:

```powershell
.\gradlew.bat assemblePlayDebug
```

### 4. Upload to Play Console

Play Console → **Release** → **Production** (or internal testing) → **Create new release** →
upload `app-play-release.aab`.

### Troubleshooting

| Issue | Fix |
| --- | --- |
| Release build unsigned | Set `RELEASE_*` keys in `local.properties` |
| Tip jar section missing | Create consumable products matching `DONATION_PRODUCT_IDS` in Play Console; test with a licensed tester account |
| Donation links missing | F-Droid: fill in the placeholders in `app/src/fdroid/.../donation/DonationLinks.kt`. Play: expected — the Play build ships no external links ([ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md)) |
| `verifyFdroidFlavorIsClean` fails | A dependency reached the F-Droid classpath — move it to `playImplementation` or exclude the transitive pull |

## Privacy & Analytics

Optional data sharing is **opt-in and off by default**. On first launch you choose what to enable; change anytime in Settings. Crash-reporting and analytics switches appear only in builds that can actually send them, so the F-Droid build shows neither.

| Feature | Build | Default | What is sent |
| --- | --- | --- | --- |
| **Crash reporting** (Sentry) | `play` only | Off | Anonymous crashes and ANRs |
| **Usage analytics** (PostHog) | `play` only | Off | Anonymous screens and events |
| **Crowdsource data** | Both | Off | App package names and beta status to betamuncher.com |

The F-Droid APK never links Sentry, PostHog, or Play Billing. Play builds skip SDK init when API keys are blank in `local.properties`.

Crowdsource uploads are signed with a per-device HMAC key that is generated on first use and stored encrypted on the device. The APK does not contain a shared crowdsource signing secret. Uploads only happen after you complete the first-run privacy prompt **and** turn crowdsourcing on — both default to off.

Your Google sign-in happens in an in-app browser restricted to Google-owned https origins, with the
origin shown above the page at all times. The browser's own cookies, cache, and history are wiped
the moment the session is captured, and the session is kept only in encrypted device storage —
never written anywhere unencrypted, and never uploaded. The full threat model, and why a Chrome
Custom Tab cannot be used, is in
[SECURITY.md](SECURITY.md#sign-in-surface).

Optional keys (gitignored `local.properties`):

```properties
SENTRY_DSN=
POSTHOG_API_KEY=
```

## Legal

- [Privacy Policy](https://betamuncher.com/privacy)
- [Terms of Service](https://betamuncher.com/terms)
- [License](LICENSE) (GPL-3.0-or-later)
