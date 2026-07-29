## What & why

<!-- What does this change do, and what problem does it solve? Link the issue if there is one. -->

Closes #

## Flavor impact

<!-- The flavor axis is the distribution channel, not a feature tier: `fdroid` (F-Droid/sideload)
     and `play` (Play Store). Both ship every feature. See ADR-0012. -->

- [ ] Behaviour is identical in both flavors, or the difference is deliberate and described above
- [ ] No feature was gated behind payment, subscription, or build flavor
- [ ] Nothing was added to the `fdroid` classpath that links Sentry, PostHog, or Play Billing

## Data & privacy

- [ ] No new network calls, or new calls are documented and gated on the relevant consent flag
- [ ] No secrets, API keys, or DSNs added to `core` / the `fdroid` flavor
- [ ] Room schema unchanged, or a migration + exported schema in `core/schemas/` is included

## Verification

<!-- Paste the commands you actually ran. -->

- [ ] `./gradlew assembleFdroidDebug assembleFdroidRelease`
- [ ] `./gradlew assemblePlayDebug`
- [ ] `./gradlew :app:verifyFdroidFlavorIsClean`
- [ ] `./gradlew :core:testDebugUnitTest`
- [ ] `./gradlew lint`

## Notes for reviewers

<!-- Screenshots for UI changes, tricky trade-offs, follow-up work. -->
