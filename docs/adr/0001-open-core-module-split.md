# ADR-0001: Open-core split via Hilt module replacement

**Status:** Superseded by [ADR-0012](0012-retire-the-paywall.md)

## Context

BetaMuncher ships two products from one codebase: a fully functional free build (F-Droid,
sideload) and a paid build (Play Store) with wishlist monitoring, auto-enrollment, and billing.
Three constraints shaped the split:

1. The privacy-sensitive code — login, cookie handling, crowdsource upload — must be auditable by
   anyone. That is the entire credibility argument for asking users to hand the app a Google
   session.
2. Premium code cannot be published, and the free build must compile and ship without it. A
   contributor cloning only the public repo must get a working app, not a broken build.
3. The free build must not contain dead premium code paths, upsell dialogs, or dangling entry
   points that lead nowhere.

Alternatives considered: two separate applications (duplicated UI and data layers, divergent bug
fixes); a single build with a runtime `isPremium` flag (premium code ships to everyone and is
reverse-engineerable); build-time source-set copying (unreviewable, breaks IDE tooling).

## Decision

Split the app into `core/` (all shared code, GPL-3.0-or-later), `app/` (thin shell defining `free` and
`pro` product flavors), and an optional `:premium` module from a private sibling repo. Premium
behavior enters through **one interface**, `PremiumFeatures`, bound per flavor by a Hilt module:

- Free flavor binds `NoOpPremiumFeatures` with `isProBuild = false`.
- Pro flavor binds `PremiumFeaturesImpl` from `:premium` with `isProBuild = true`.

`settings.gradle.kts` includes `:premium` only when `../betamuncher-premium/premium` exists, so the
public repo builds standalone. `isProBuild` — not `isPremium` — gates UI *visibility*; `isPremium`
gates entitlement within pro builds.

## Consequences

- The free APK has no premium classes on the classpath at all, so premium logic cannot be
  extracted from it.
- Every premium capability must be expressible through `PremiumFeatures`. Widening that interface
  is the real cost of adding a premium feature, and it is deliberately visible in the public repo.
- Two gating flags exist and are easy to confuse. Using `isPremium` where `isProBuild` belongs
  produces a dead-end upsell in the free build — the exact outcome this ADR forbids.
- Pro builds cannot be produced from the public repo alone. CI for the public repo builds free
  only.

## Enforced by

- [settings.gradle.kts](../../settings.gradle.kts) — conditional `:premium` inclusion
- [app/build.gradle.kts](../../app/build.gradle.kts) — `flavorDimensions "tier"`, `proImplementation`
- [core/.../premium/PremiumFeatures.kt](../../core/src/main/java/com/betamuncher/app/premium/PremiumFeatures.kt)
- [app/src/free/.../di/PremiumModule.kt](../../app/src/free/java/com/betamuncher/app/di/PremiumModule.kt)
