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

BetaMuncher uses Sentry (crash reporting) and PostHog (analytics) on **pro builds only**, with **opt-in consent** (default off). **No API keys are required to build or run the app**; when keys are not configured, both SDKs are silently skipped on pro.

### Free build (recommended for contributors)

Builds a fully functional app **without** Pro UI (no wishlist icon, no billing upsell):

```bash
./gradlew assembleFreeDebug
```

APK output: `app/build/outputs/apk/free/debug/app-free-debug.apk`

### Pro build

Requires the private `betamuncher-premium` repo cloned at `../betamuncher-premium/premium`:

```bash
./gradlew assembleProDebug
```

The premium module must implement `PremiumFeatures.isProBuild = true` in `PremiumFeaturesImpl`.

### Release versioning

Before building for Play upload, bump `versionCode` in `app/build.gradle.kts`; it must increase for every upload. The current scheme is `major*10000 + minor*100 + patch`, so `0.1.0` uses `versionCode = 100`.

### Optional local.properties

```properties
SENTRY_DSN=your_dsn_here
POSTHOG_API_KEY=your_key_here
```

## Code of Conduct

This project follows the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). By participating, you agree to uphold this code.

## License

By interacting with this project, you agree that any feedback or suggestions you provide may be used by the project maintainers under the [GNU General Public License v3.0 or later](LICENSE).
