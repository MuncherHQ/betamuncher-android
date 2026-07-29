# BetaMuncher Android

A free Android app that finds open beta programs for your installed Google Play apps — plus a crowdsourced directory of open betas at [betamuncher.com](https://betamuncher.com).

## Open Core Model

BetaMuncher's core scanning, UI, and privacy-sensitive code (login flow, data sync, cookie handling) are fully open source under GPL-3.0-or-later. Premium features (wishlist monitoring, auto-enrollment, in-app batch enroll) ship only in the **pro** Play Store flavor. The **free** flavor is a complete app with no Pro upsell UI — wishlist and other Pro entry points are hidden entirely.

| Free (`assembleFree*`) | Pro (`assemblePro*`, Play Store) |
| --- | --- |
| Beta scanning for installed apps | Everything in free, plus: |
| Google Play session & cookie handling | Wishlist monitoring & auto-checking |
| One-click enrollment (opens Play in browser) | In-app batch enroll/unenroll |
| In-app enrollment — single app (experimental, Settings) | In-app batch enroll/unenroll (Pro subscription) |
| Slot-opening notifications | Optional auto-enroll when slots open (Settings, off by default) |
| Search, filter, sort, grid/list view | Enrollment history & subscription billing |
| Version changelog tracking | Wishlist screen & slot notifications |
| App hide list | |
| Crowdsourced directory | |
| Configurable scan interval | |

## How It Works

BetaMuncher runs on your Android device and uses your own Google Play session to detect which of your installed apps have open beta programs available. You sign in once through Google in an in-app browser; session cookies are stored on-device (encrypted) and used for status checks. Discovered betas can be anonymously reported to the server, building a crowdsourced directory visible to everyone.

Status is determined by scraping Google Play's beta testing HTML (`/apps/testing/{package}`). The parser recognizes open, enrolled, full, none, and unknown states, including messages like "already a beta tester" and "account isn't eligible".

## Features (free build)

- **Beta detection** — Open, enrolled, full, none, and unknown for installed apps
- **Search & filter** — Search by name or package; filter by status
- **Sort** — By status, name (A–Z / Z–A), or recently checked
- **Grid/list view** — Toggle layouts from the top bar
- **One-click enrollment** — Opens the Play beta page in your browser (default)
- **In-app enrollment** — (Experimental, Settings) Enroll or leave a single app without the browser
- **Enroll all** — Opens the Play beta page for each open app (browser, not in-app batch)
- **Slot-opening notifications** — Alert when a full/closed beta opens slots
- **App hide list** — Long-press to hide apps from the main list
- **Version changelog** — Track beta version changes per app
- **Configurable scan interval** — 1, 3, 6, 12, or 24 hours
- **Crowdsourced directory** — Opt-in anonymous status sharing

Pro-only features (wishlist icon, wishlist screen, in-app batch enroll-all, billing) are **not shown** in the free flavor.

## Project Structure

```
betamuncher-android/        (this repo — public, open source)
├── app/
│   ├── src/main/           — MainActivity, BetaMuncherApp
│   └── src/free/           — Free-flavor Hilt module (NoOpPremiumFeatures)
├── core/                   — Shared library (data, UI, workers, theme)
├── docs/adr/               — Architecture decision records
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts     — Includes :premium when sibling repo exists
├── LICENSE                 — GPL-3.0-or-later
├── CLAUDE.md
├── AGENTS.md
├── CONTRIBUTING.md
├── SECURITY.md
└── CODE_OF_CONDUCT.md

betamuncher-premium/        (private repo — optional for pro builds)
└── premium/                — Billing, PremiumFeaturesImpl, wishlist logic
```

Architecture decision records are in [`docs/adr/`](docs/adr/README.md).

- **`core/`** — All shared code: data layer, UI, DI (except flavor-specific premium binding), workers.
- **`app/`** — Application shell. Product flavors: **`free`** (F-Droid / open source) and **`pro`** (Play Store).
- **`premium/`** _(private)_ — Real premium implementation; linked only for `pro` via `proImplementation`.

## Development

> Requires **JDK 21** (Temurin) and an Android SDK. Android Studio with the Kotlin and Compose
> plugins is the easiest setup, but the Gradle tasks below work from the command line too. Modules
> compile to Java 17 bytecode — that is deliberate. See [CONTRIBUTING.md](CONTRIBUTING.md) for a
> full walkthrough.

```bash
# Free build (this repo alone — no premium module required)
./gradlew assembleFreeDebug
./gradlew assembleFreeRelease

# Pro build (requires the PRIVATE ../betamuncher-premium/premium cloned adjacent)
./gradlew assembleProDebug
./gradlew assembleProRelease

# Unit tests (JVM + Robolectric, all under core/src/test/)
./gradlew :core:testDebugUnitTest

# Lint
./gradlew lint
```

Output APK (free debug): `app/build/outputs/apk/free/debug/app-free-debug.apk`

> **Build `free`.** The `pro` flavor links `betamuncher-premium`, a private repository restricted to
> the core team. Without it `settings.gradle.kts` never includes `:premium` and the `pro` tasks fail
> to resolve. The free flavor is a complete, fully functional app.

### Free vs pro behavior

| | Free flavor | Pro flavor |
| --- | --- | --- |
| `PremiumFeatures` binding | `NoOpPremiumFeatures` (`app/src/free/.../PremiumModule.kt`) | `PremiumFeaturesImpl` (premium module) |
| `isProBuild` | `false` — Pro UI hidden | `true` — wishlist & billing UI shown |
| `isPremium` | always `false` | subscription state from billing |

When updating the premium module, `PremiumFeaturesImpl` must implement `override val isProBuild = true`.

## Play Store release (pro bundle)

Use the **pro** flavor for Google Play. The **free** flavor is for F-Droid / sideloading and does not include billing or wishlist.

### 1. Clone the premium repo

Both repos must sit side by side:

```
C:\@Farzad\Repos\betamuncher\
├── betamuncher-android\
└── betamuncher-premium\
    └── premium\
```

Gradle auto-includes `:premium` when that folder exists (`settings.gradle.kts`).

### 2. Create a release keystore (once)

From PowerShell:

```powershell
cd C:\@Farzad\Repos\betamuncher\betamuncher-android
keytool -genkey -v -keystore betamuncher-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias betamuncher
```

Add signing entries to `local.properties` (see `local.properties.example`). The keystore file is gitignored (`*.jks`).

### 3. Configure Google Play Billing

In [Play Console](https://play.google.com/console) → your app → **Monetize** → **Subscriptions**, create a subscription with product ID **`betamuncher_pro`** (or set `SUBSCRIPTION_PRODUCT_ID` in `gradle.properties` / premium `build.gradle.kts`).

Upload at least one **pro** build before subscriptions can be tested.

### 4. Build the App Bundle (AAB)

```powershell
cd C:\@Farzad\Repos\betamuncher\betamuncher-android
.\gradlew.bat bundleProRelease
```

Output: `app\build\outputs\bundle\proRelease\app-pro-release.aab`

For a local test APK instead:

```powershell
.\gradlew.bat assembleProDebug
```

Output: `app\build\outputs\apk\pro\debug\app-pro-debug.apk`

### 5. Upload to Play Console

Play Console → **Release** → **Production** (or internal testing) → **Create new release** → upload `app-pro-release.aab`.

Use **internal testing** first to verify wishlist icon, subscription purchase flow, and in-app batch enroll.

### Troubleshooting

| Issue | Fix |
| --- | --- |
| `:premium` not found | Clone `betamuncher-premium` adjacent to android repo |
| Release build unsigned | Set `RELEASE_*` keys in `local.properties` |
| Wishlist / billing missing | Must be **pro** flavor (`isProBuild = true`), not free |
| Purchase flow does nothing | Create subscription `betamuncher_pro` in Play Console; test with licensed tester account |

## Privacy & Analytics

Optional data sharing is **opt-in and off by default**. On first launch you choose what to enable; change anytime in Settings → Privacy.

| Feature | Build | Default | What is sent |
| --- | --- | --- | --- |
| **Crash reporting** (Sentry) | Pro only | Off | Anonymous crashes and ANRs |
| **Usage analytics** (PostHog) | Pro only | Off | Anonymous screens and events |
| **Crowdsource data** | Free & Pro | Off | App package names and beta status to betamuncher.com |

The free/F-Droid APK never links Sentry or PostHog. Pro builds skip SDK init when API keys are blank in `local.properties`.

Crowdsource uploads are signed with a per-device HMAC key that is generated on first use and stored encrypted on the device. The APK does not contain a shared crowdsource signing secret. Uploads only happen after you complete the first-run privacy prompt **and** turn crowdsourcing on — both default to off.

Optional keys (gitignored `local.properties`):

```properties
SENTRY_DSN=
POSTHOG_API_KEY=
```

## Legal

- [Privacy Policy](https://betamuncher.com/privacy)
- [Terms of Service](https://betamuncher.com/terms)
- [License](LICENSE) (GPL-3.0-or-later)
