# BetaMuncher Android

A free Android app that finds open beta programs for your installed Google Play apps — plus a crowdsourced directory of open betas at [betamuncher.com](https://betamuncher.com).

## Open Core Model

BetaMuncher's core scanning, UI, and privacy-sensitive code (login flow, data sync, cookie handling) are fully open source under GPL-3.0-or-later. Premium features (auto-enrollment, wishlist monitoring, batch operations) are available in the Google Play version. This repo builds a complete, functional free version of the app.

| What's Open | What's Premium |
| --- | --- |
| Beta scanning for installed apps | Wishlist monitoring & auto-checking |
| Google Play session & cookie handling | Auto-enrollment when slots open |
| One-click enrollment | Batch enroll/unenroll |
| Slot-opening notifications | Advanced notification scheduling |
| Search, filter, sort | Enrollment history |
| Version changelog tracking | — |
| Crowdsourced directory | — |

## How It Works

BetaMuncher runs on your Android device and uses your own Google Play session to detect which of your installed apps have open beta programs available. Discovered betas are anonymously reported to the server, building a crowdsourced directory visible to everyone.

## Features

- **Beta detection** — Detects open, enrolled, full, and closed beta programs for all installed apps
- **Search & filter** — Search apps by name or package, filter by beta status
- **Sort** — Sort by status, name (A-Z/Z-A), or recently checked
- **Grid/list view** — Toggle between list and grid layouts
- **One-click enrollment** — Enroll, leave, or view beta programs directly from the app
- **In-app enrollment** — (Experimental) Enroll/leave betas without opening the browser
- **Slot-opening notifications** — Get notified when a previously full beta opens slots
- **App hide list** — Long-press to hide apps you don't want to see
- **Version changelog tracking** — Track beta version changes with changelog history
- **Configurable scan interval** — Check for betas every 1, 3, 6, 12, or 24 hours
- **Crowdsourced directory** — Anonymously contribute to the open betas directory

## Project Structure

```
betamuncher-android/        (this repo — public, open source)
├── app/                    — Application shell (entry point, Hilt app)
├── core/                   — Shared library module (all features, UI, data layer)
├── gradle/                 — Gradle wrapper
├── build.gradle.kts        — Root build config
├── settings.gradle.kts     — Module includes (app, core, optional premium)
├── LICENSE                 — GPL-3.0-or-later
├── CLAUDE.md               — AI assistant guidance
├── AGENTS.md               — AI agent quick reference
├── CONTRIBUTING.md
├── SECURITY.md
└── CODE_OF_CONDUCT.md

betamuncher-premium/        (private repo — premium features)
└── premium/                — Premium Android module (billing, auto-enrollment, wishlist)
```

The app uses a multi-module architecture:

- **`core/`** — All shared code: data layer, UI screens, DI, workers, theme. This is what gets audited.
- **`app/`** — Thin application shell with `BetaMuncherApp` and `MainActivity`. Defines product flavors (`free` and `pro`).
- **`premium/`** _(private repo)_ — Premium feature implementations. Only included in the Play Store build.

## Development

> Requires **Android Studio** with Kotlin and Compose plugins

```bash
# Free build (from this repo alone)
./gradlew assembleFreeDebug
./gradlew assembleFreeRelease

# Pro build (requires premium module adjacent)
./gradlew assembleProDebug
./gradlew assembleProRelease
```

## Privacy & Analytics

BetaMuncher uses **Sentry** for crash reporting and **PostHog** for product analytics. Both are opt-out:

- **Crash reporting** (Sentry) — Captures crashes and ANRs to help fix bugs. No personal data is collected. Opt out in Settings > Privacy.
- **Product analytics** (PostHog) — Tracks anonymous usage events (screen views, sync counts, enrollment actions) to improve the app. Opt out in Settings > Privacy.

Both SDKs are **disabled by default** for open-source builds — they only activate when API keys are configured in `local.properties`. If you build from source without keys, no data is ever sent.

## Legal

- [Privacy Policy](https://betamuncher.com/privacy)
- [Terms of Service](https://betamuncher.com/terms)
- [License](LICENSE) (GPL-3.0-or-later)
