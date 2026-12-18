# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **This is the single authoritative guide to the code for this repo.** `AGENTS.md` points to this
> file; do not duplicate content there. It also links to the
> [working agreement for agents](docs/agent/working-agreement.md) (issues, branches, draft PRs, status comments,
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

## Architecture (On-Demand Reference)

**Public open-source Android app** (GPL-3.0-or-later) with two modules: `core/` (all features: data, UI, DI, workers, theme) and `app/` (thin shell defining `fdroid` and `play` distribution flavors). **No paid tier or feature gating** ([ADR-0012](docs/adr/0012-retire-the-paywall.md)): every feature ships in both flavors; `fdroid` must link zero analytics/Play Billing (`verifyFdroidFlavorIsClean`).

Read [`docs/architecture.md`](docs/architecture.md) on demand for full details:
- Module Structure, Distribution Flavors (`fdroid` vs `play`), and Donations
- Google Play Auth & Beta Checking (WebView-only login, rate limits, enrollment serialization)
- Data Flow, Key Architectural Patterns, Room + DataStore Database, Analytics
- Key Files map, Shared UI Components, and Test Suite catalog

Read [`docs/adr/README.md`](docs/adr/README.md) before changing sync, login, enrollment, storage, or the flavor split.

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
