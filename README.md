<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" width="112" alt="BetaMuncher app icon">

# BetaMuncher

**Find open Google Play beta programs for the apps you already have, and join them in a tap.**

[![Build & Test](https://github.com/MuncherHQ/betamuncher-android/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/MuncherHQ/betamuncher-android/actions/workflows/build.yml)
[![CodeQL](https://github.com/MuncherHQ/betamuncher-android/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/MuncherHQ/betamuncher-android/actions/workflows/codeql.yml)
[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84.svg?logo=android&logoColor=white)](#build-from-source)
[![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF.svg?logo=kotlin&logoColor=white)](#architecture)

[Website](https://betamuncher.com) ·
[Privacy policy](https://betamuncher.com/privacy) ·
[Report a bug](https://github.com/MuncherHQ/betamuncher-android/issues/new/choose) ·
[Discussions](https://github.com/MuncherHQ/betamuncher-android/discussions)

</div>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="24%" alt="Home: installed apps with their beta status">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="Grid view of installed apps">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="24%" alt="Watchlist of apps that are not installed">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="24%" alt="Enrollment history">
</p>

BetaMuncher checks the apps on your phone against their Google Play testing pages and shows
which ones run a beta program, whether it is open or full, and whether you are already in. It
watches for full betas to open new slots, can join them for you, and, if you opt in, adds what it
finds to a public directory of open betas at [betamuncher.com](https://betamuncher.com).

It is free and fully open source, including the privacy-sensitive parts: the sign-in flow, cookie
handling and the crowdsource upload. There are no ads, no subscriptions and no paid tier. Every
feature ships in every build ([ADR-0012](docs/adr/0012-retire-the-paywall.md)).

## Features

- **Beta detection.** Shows open, enrolled, full, none and unknown for installed apps, including
  preinstalled apps Play has updated (Gmail, Maps, Chrome)
- **Search, filter and sort.** Search by name or package, filter by status, sort by status, name
  or last check, in a list or grid layout
- **One-tap enrollment.** Opens the app's Play beta page in your browser. Optional in-app
  enrollment (Settings) joins or leaves without leaving the app, including **Enroll all**
- **Watchlist.** Tap the bell on a full beta, or add an app you have not installed by package name or
  a pasted Play link. Full betas on the list are checked about every hour until you join
- **Slot alerts and auto-enroll.** Get notified when a full beta opens slots. Auto-enroll is off
  by default and posts a notification for each beta it joins. Signing out turns auto-enroll off
  and keeps your Watchlist on this device.
- **Enrollment history.** A record of in-app joins and leaves, manual and automatic
- **Sign-in reminder.** One notification when Google stops accepting your session, so background
  checks never stop silently
- **Hide list and changelog.** Long-press to hide an app; track beta version changes per app
- **Background checks.** Every 1, 3, 6, 12 or 24 hours
- **Crowdsourced directory.** Opt-in, anonymous status sharing

## Download

> [!NOTE]
> BetaMuncher has not had its first release yet. Google Play and F-Droid listings are in
> preparation. Until they are live, you can [build it from source](#build-from-source).
> Releases will appear on the
> [Releases page](https://github.com/MuncherHQ/betamuncher-android/releases).

## How it works

You sign in to your own Google account once, in an in-app browser restricted to Google-owned
origins. The resulting session cookies stay on your device, encrypted, and are used only to talk
to Google Play.

For each installed app, BetaMuncher requests that app's Play testing page
(`play.google.com/apps/testing/<package>`) with your session and reads its status from the page:
open, enrolled, full, none or unknown. The parser recognizes messages such as "already a beta
tester" and "account isn't eligible", and requests are paced so a scan never hammers Play.
Background checks run on WorkManager. The design and its trade-offs are recorded in
[ADR-0002](docs/adr/0002-play-html-scraping-with-user-session.md) and
[ADR-0006](docs/adr/0006-beta-check-resilience-and-rate-limiting.md).

## Privacy

Optional data sharing is **opt-in and off by default**. On first launch you choose what to
enable, and you can change it at any time in Settings. Telemetry switches appear only in builds
that can actually send telemetry, so the F-Droid build shows neither.

| Feature | Build | Default | What is sent |
| --- | --- | --- | --- |
| **Crash reporting** (Sentry) | `play` only | Off | Anonymous crashes and ANRs |
| **Usage analytics** (PostHog) | `play` only | Off | Anonymous screens and events, never an app identifier |
| **Crowdsource data** | Both | Off | App names, package names and beta status, for apps that have a beta, to betamuncher.com |

- **Your Google session never leaves the device.** The sign-in browser's cookies, cache and
  history are wiped the moment the session is captured, and the session is kept only in encrypted
  storage. The full threat model, including why a Chrome Custom Tab cannot be used, is in
  [SECURITY.md](SECURITY.md#sign-in-surface).
- **Your app list is not uploaded.** Crowdsourcing sends only apps with an actual beta program
  (open, enrolled or full). Apps with no beta, unknown status or hidden apps never leave the
  device ([details](SECURITY.md#query_all_packages)).
- **No shared secret in the APK.** Uploads are signed with a per-device key generated on first
  use and stored encrypted. You can stop sharing and request deletion in Settings.

## Build flavors

The two flavors are distribution channels, not feature tiers. They differ only in which
third-party SDKs they link and, for Play policy, whether external funding links ship.

| | `fdroid` (F-Droid, sideload) | `play` (Google Play) |
| --- | --- | --- |
| All app features | Yes | Yes |
| Crash reporting (Sentry) | Not on the classpath | Opt-in, off by default |
| Usage analytics (PostHog) | Not on the classpath | Opt-in, off by default |
| In-app tip jar (Play Billing) | Not on the classpath | Yes |
| Upload attestation (Play Integrity) | Not on the classpath | Off unless configured at build time |
| External donation links | Yes | No, per Play policy ([ADR-0014](docs/adr/0014-funding-links-are-fdroid-only.md)) |

The F-Droid flavor's freedom from trackers and proprietary billing is enforced by the build:
`./gradlew :app:verifyFdroidFlavorIsClean` fails if `io.sentry`, `com.posthog`,
`com.android.billingclient`, `com.google.android.play` or `com.google.android.gms` reaches its
runtime classpath, including transitively. CI runs it
before any APK is trusted.

## Build from source

You need **JDK 21** (Temurin) and the Android SDK. Android Studio is the easiest setup, but
everything works from the command line. No API keys, tokens or private modules are required.

```bash
git clone https://github.com/MuncherHQ/betamuncher-android.git
cd betamuncher-android

./gradlew assembleFdroidDebug          # F-Droid flavor: no analytics SDKs, no billing
./gradlew assemblePlayDebug            # Play flavor: opt-in telemetry and the tip jar

./gradlew :core:testDebugUnitTest      # unit tests (JVM + Robolectric)
./gradlew staticAnalysis lint          # detekt, ktlint and Android Lint
```

On Windows, use `.\gradlew.bat` with the same task names. The debug APK lands in
`app/build/outputs/apk/fdroid/debug/`. Debug builds include a demo mode (tap the lock icon on the
sign-in screen five times) that exercises the UI with fabricated data and no Google account.

[CONTRIBUTING.md](CONTRIBUTING.md) has the full setup and the checks CI runs. Maintainer release
steps are in [docs/release/RELEASING.md](docs/release/RELEASING.md).

## Architecture

Kotlin, Jetpack Compose with Material 3 Expressive, Hilt, Room, DataStore, WorkManager and
OkHttp, targeting Android 8.0 (API 26) and up.

```
betamuncher-android/
├── app/                 Application shell and the two flavors
│   ├── src/fdroid/      No-op analytics, external funding links
│   └── src/play/        Sentry/PostHog bindings, Play Billing tip jar
├── core/                Every feature: data, UI, DI, workers, theme
├── docs/adr/            Architecture decision records
├── docs/release/        Release process and the F-Droid recipe
├── fastlane/metadata/   Store listing text and screenshots
└── scripts/             Store screenshot pipeline and asset helpers
```

- **[Architecture decision records](docs/adr/README.md)** explain *why* the code is built the way
  it is: scraping with the user's session, encrypted storage, sync signing, the flavor split.
- **[CLAUDE.md](CLAUDE.md)** is the detailed guide to how the code works today, written for
  AI coding agents and equally useful to humans.

## Contributing

Bug reports, beta-detection reports, ideas and pull requests are welcome. Please read
[CONTRIBUTING.md](CONTRIBUTING.md) first. This project follows the
[Contributor Covenant](CODE_OF_CONDUCT.md).

## Security

Please do not report vulnerabilities in public issues. See [SECURITY.md](SECURITY.md) for how to
report privately, and for the app's threat model.

## License

Copyright © 2025–2026 the BetaMuncher authors.

BetaMuncher is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License](LICENSE) as published by the Free Software Foundation, either version 3
of the License, or (at your option) any later version (`GPL-3.0-or-later`). It is distributed in
the hope that it will be useful, but WITHOUT ANY WARRANTY; see the license for details.

The Gradle wrapper scripts (`gradlew`, `gradlew.bat`) are Gradle's own files, under the Apache
License 2.0 stated in their headers.

---

<sub>BetaMuncher is an independent project. It is not affiliated with, endorsed by or sponsored by
Google LLC. Google Play is a trademark of Google LLC. Screenshots use demo data; the app names and
icons shown belong to their respective owners. See the [privacy policy](https://betamuncher.com/privacy)
and [terms of service](https://betamuncher.com/terms).</sub>
