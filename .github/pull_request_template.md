## What & why

<!-- What does this change do, and what problem does it solve? Link the issue if there is one. -->

Closes #

Written by: <!-- your name, or for a PR an AI agent wrote, its tool and model (for example: Claude Code, Opus 5.5) -->

## Flavor impact

<!-- The flavor axis is the distribution channel, not a feature tier: `fdroid` (F-Droid/sideload)
     and `play` (Play Store). Both ship every feature. See ADR-0012. -->

- [ ] Behaviour is identical in both flavors, or the difference is deliberate and described above
- [ ] No feature was gated behind payment, subscription, or build flavor
- [ ] Nothing was added to the `fdroid` classpath that links Sentry, PostHog, Play Billing, or Google Play libraries

## Data & privacy

- [ ] No new network calls, or new calls are documented and gated on the relevant consent flag
- [ ] No secrets, API keys, or DSNs added to `core` / the `fdroid` flavor
- [ ] Room schema unchanged, or a migration + exported schema in `core/schemas/` is included

## Verification

<!-- Tick what you ran; CI runs all of it and every step is blocking. -->

- [ ] `./gradlew assembleFdroidDebug assembleFdroidRelease assemblePlayDebug`
- [ ] `./gradlew :app:verifyFdroidFlavorIsClean`
- [ ] `./gradlew :core:testDebugUnitTest :app:testFdroidDebugUnitTest :app:testPlayDebugUnitTest`
- [ ] `./gradlew coverage`
- [ ] `./gradlew staticAnalysis lint`
- [ ] Sign-in, cookie or User-Agent change: verified with a real sign-in on a device
- [ ] Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/)

## Notes for reviewers

<!-- Screenshots for UI changes, tricky trade-offs, follow-up work. -->
