## What & why

<!-- What does this change do, and what problem does it solve? Link the issue if there is one. -->

Closes #

## Flavor impact

<!-- BetaMuncher is open-core: `free` (F-Droid/sideload) and `pro` (Play Store). -->

- [ ] Free flavor behaviour unchanged, or intentionally changed (described above)
- [ ] No Pro-only UI, upsell dialogs, or dead-end navigation added to the free flavor
- [ ] If a `PremiumFeatures` member changed, the mirror stub in the premium repo
      (`core/src/main/java/com/betamuncher/app/premium/PremiumFeatures.kt`) was updated too

## Data & privacy

- [ ] No new network calls, or new calls are documented and gated on the relevant consent flag
- [ ] No secrets, API keys, or DSNs added to `core` / the free flavor
- [ ] Room schema unchanged, or a migration + exported schema in `core/schemas/` is included

## Verification

<!-- Paste the commands you actually ran. -->

- [ ] `./gradlew assembleFreeDebug assembleFreeRelease`
- [ ] `./gradlew :core:testDebugUnitTest`
- [ ] `./gradlew lint`
- [ ] Pro flavor built (`./gradlew assembleProDebug`) — or N/A, no premium repo access

## Notes for reviewers

<!-- Screenshots for UI changes, tricky trade-offs, follow-up work. -->
