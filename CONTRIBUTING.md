# Contributing to BetaMuncher

Thank you for your interest in BetaMuncher! This project follows an **issues-only** contribution model. We are not currently accepting pull requests from external contributors.

## How to Contribute

### Reporting Bugs

If you find a bug, please open an issue with:

- A clear, descriptive title
- Steps to reproduce the issue
- Expected behavior vs. actual behavior
- Your Android version and device model (for Android issues)
- Screenshots or logs if applicable

### Requesting Features

Feature requests are welcome! Please open an issue describing:

- The problem you're trying to solve
- Your proposed solution
- Any alternatives you've considered

### Security Vulnerabilities

Please do **not** open a public issue for security vulnerabilities. Instead, see [SECURITY.md](SECURITY.md) for responsible disclosure instructions.

## What We Don't Accept

- **Pull requests**: We are not accepting PRs at this time. The codebase is maintained by the core team.
- **Premium feature requests**: Features behind BetaMuncher Pro are developed internally.

## Building from Source

### Requirements

- **JDK 21** (Temurin recommended) — this is what CI uses to run Gradle. The modules compile to
  Java 17 bytecode; that is intentional, leave it alone.
- Android SDK. Android Studio is the easy path, but a command-line SDK install works too.
- Nothing else. **No API keys are required to build or run the app.** BetaMuncher uses Sentry
  (crash reporting) and PostHog (analytics) on **pro builds only**, opt-in with consent and default
  off; when keys are not configured, both SDKs are silently skipped.

Use `./gradlew` on macOS/Linux and `.\gradlew.bat` on Windows. Gradle downloads its own
distribution — do not install Gradle separately.

### Free build — this is the one you want

The **free** flavor builds from this repository alone and is a fully functional app. It has no Pro
UI (no wishlist icon, no billing, no upsell dialogs).

```bash
./gradlew assembleFreeDebug
```

APK output: `app/build/outputs/apk/free/debug/app-free-debug.apk`

Other useful tasks:

```bash
./gradlew :core:testDebugUnitTest     # Unit tests (JVM + Robolectric, all in core/src/test/)
./gradlew lint                        # Android Lint
./gradlew assembleFreeRelease         # Free release APK (needs RELEASE_* signing keys)
```

### Pro build — requires a private repo you will not have

> **External contributors cannot build the `pro` flavor.** Build `free` instead.

The `pro` flavor links `../betamuncher-premium/premium`, a **private repository** containing the
billing, wishlist, and auto-enrollment implementations. Access is restricted to the core team, and
it is not published anywhere. `settings.gradle.kts` includes `:premium` only when that directory
exists, so on a normal clone `./gradlew assembleProDebug` will fail to resolve it.

If you do have access, clone it adjacent to this repo:

```
betamuncher/
├── betamuncher-android/     (this repo)
└── betamuncher-premium/
    └── premium/
```

```bash
./gradlew assembleProDebug
```

The premium module must implement `PremiumFeatures.isProBuild = true` in `PremiumFeaturesImpl`.

### Release versioning

Before building for Play upload, bump `versionCode` in `app/build.gradle.kts`; it must increase for every upload. The current scheme is `major*10000 + minor*100 + patch`, so `0.1.0` uses `versionCode = 100`.

### local.properties

`local.properties` is gitignored; copy `local.properties.example` and fill in what you need.
Everything in it is optional for a free debug build except `sdk.dir`, which Android Studio writes
for you (set it by hand if you build from the command line without Studio).

```properties
sdk.dir=/path/to/Android/Sdk

# Optional — pro builds only; blank means the SDKs are never initialized
SENTRY_DSN=
POSTHOG_API_KEY=
```

The `RELEASE_*` signing keys in the example file are only needed for Play Store release uploads.

### Secret scanning

Every push and pull request is scanned with [gitleaks](https://github.com/gitleaks/gitleaks)
(`.github/workflows/gitleaks.yml`), across the **whole git history** rather than just the diff. A
credential that was committed and deleted in a later commit is still in the history and still
compromised, so removing it from the working tree does not clear the check.

To run the same scan before you push:

```bash
gitleaks git . --config .gitleaks.toml --redact    # committed history
gitleaks dir . --config .gitleaks.toml --redact    # working tree, incl. untracked files
```

If it flags something that genuinely cannot be a live credential (test vectors, sample data), add an
allowlist entry to [`.gitleaks.toml`](.gitleaks.toml) explaining *why it is not a secret* — not that
it is noisy. If it flags something real, **rotate the credential first**; rewriting history is
cleanup, not remediation.

## Code of Conduct

This project follows the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). By participating, you agree to uphold this code.

## License

By interacting with this project, you agree that any feedback or suggestions you provide may be used by the project maintainers under the [GNU General Public License v3.0 or later](LICENSE).
