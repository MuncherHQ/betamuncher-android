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
- **Paid-tier proposals**: BetaMuncher has no paid tier and features are never gated behind
  payment or build flavor — see [ADR-0012](docs/adr/0012-retire-the-paywall.md).

## Building from Source

### Requirements

- **JDK 21** (Temurin recommended) — this is what CI uses to run Gradle. The modules compile to
  Java 17 bytecode; that is intentional, leave it alone.
- Android SDK. Android Studio is the easy path, but a command-line SDK install works too.
- Nothing else. **No API keys are required to build or run the app.** BetaMuncher uses Sentry
  (crash reporting) and PostHog (analytics) on **`play` builds only**, opt-in with consent and
  default off; when keys are not configured, both SDKs are silently skipped.

Use `./gradlew` on macOS/Linux and `.\gradlew.bat` on Windows. Gradle downloads its own
distribution — do not install Gradle separately.

### Building

Both flavors build from this repository alone — there is no private module, no token, and nothing
to clone alongside. **Every feature is in both builds**; they differ only in which third-party SDKs
they link (see [ADR-0012](docs/adr/0012-retire-the-paywall.md)).

```bash
./gradlew assembleFdroidDebug         # F-Droid flavor: no Sentry, no PostHog, no Play Billing
./gradlew assemblePlayDebug           # Play flavor: adds opt-in analytics + the in-app tip jar
```

APK output: `app/build/outputs/apk/fdroid/debug/app-fdroid-debug.apk`

Other useful tasks:

```bash
./gradlew :core:testDebugUnitTest     # Unit tests (JVM + Robolectric, all in core/src/test/)
./gradlew lint                        # Android Lint
./gradlew :app:verifyFdroidFlavorIsClean  # Fails if a tracker or billing reaches the F-Droid build
./gradlew assembleFdroidRelease       # Release APK (needs RELEASE_* signing keys)
```

If you add a dependency, run `verifyFdroidFlavorIsClean` before you push: it walks the resolved
runtime graph, so a *transitive* pull of Sentry, PostHog, or Play Billing fails just as loudly as a
direct one.

### Release versioning

Before building for Play upload, bump `versionCode` in `app/build.gradle.kts`; it must increase for every upload. The current scheme is `major*10000 + minor*100 + patch`, so `0.1.0` uses `versionCode = 100`.

### local.properties

`local.properties` is gitignored; copy `local.properties.example` and fill in what you need.
Everything in it is optional for a debug build except `sdk.dir`, which Android Studio writes for
you (set it by hand if you build from the command line without Studio).

```properties
sdk.dir=/path/to/Android/Sdk

# Optional — play builds only; blank means the SDKs are never initialized
SENTRY_DSN=
POSTHOG_API_KEY=

# Optional — play builds only; consumable product ids backing the in-app tip jar
DONATION_PRODUCT_IDS=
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
