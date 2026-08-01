# ADR-0012: Retire the paywall; flavors are distribution channels, not tiers

**Status:** Accepted — amended by [ADR-0014](0014-funding-links-are-fdroid-only.md)

**Supersedes:** [ADR-0001](0001-open-core-module-split.md)

> **Amendment:** The Decision clause that "External funding links (GitHub Sponsors, Ko-fi) show in
> every build" is superseded by [ADR-0014](0014-funding-links-are-fdroid-only.md). Links ship on
> F-Droid only; the Play build uses the in-app tip jar alone. The decision to retire the paywall is
> unchanged.

## Context

[ADR-0001](0001-open-core-module-split.md) split the app into a public `core`/`app` and a private
`:premium` module bound in on the `pro` flavor, so that wishlist monitoring, auto-enrollment,
batch enroll, and enrollment history could be sold as a subscription. Two years of that structure
produced the following facts, which are the reason it is being reversed:

1. **The paywalled code was thin, and its dependencies were already open.** `:premium` was 749
   lines, of which 297 (40%) was Google Play Billing — the machinery for taking the money, not the
   thing being sold. Everything of substance it called (`BetaEnrollmentService`, `BetaChecker`,
   `BetaRepository`, `WishlistDao`) and every screen it fed (`WishlistScreen`,
   `EnrollmentHistoryScreen`, `AddToWishlistDialog`) was already GPL-3.0-or-later in `core`. The moat was
   a 452-line orchestration layer over open code.

2. **The split had produced a regression that the structure made invisible.** `SettingsScreen`
   rendered the in-app enrollment toggle only `if (!isProBuild)`, and `HomeViewModel.enrollAll`
   hard-failed on pro builds without a subscription. A Play Store user who did not subscribe
   therefore got **strictly less** than the F-Droid user. ADR-0001's "Consequences" anticipated
   exactly this failure mode — "using `isPremium` where `isProBuild` belongs produces a dead-end
   upsell" — and having two flags to confuse was enough to cause it anyway.

3. **The paywall taxed the asset it was supposed to fund.** BetaMuncher's durable asset is the
   crowdsourced dataset behind `POST /api/sync`, whose value compounds with install count. The
   paywalled users — heavy wishlisters, bulk enrollers — are precisely the highest-value data
   contributors. Charging them suppressed the thing the project actually runs on.

4. **Nothing had shipped.** At the time of this decision the app was at `versionCode = 100` /
   `0.1.0`, with no git tags and no Play listing. There were zero subscribers, so there was no
   grandfathering, refund, or migration to design. This was the cheapest moment the decision would
   ever cost, and it would only get more expensive after the first paying user.

The paid path was also the *worse* implementation in two places. `BatchEnrollService` hardcoded a
`5_100L` rate-limit delay — the duplicated constant
[ADR-0008](0008-enrollment-serialization-and-rate-limits.md) explicitly forbids — where the free
path in `HomeViewModel.enrollAll` derived it from `BetaEnrollmentService.MIN_ACTION_SPACING_MS` and
additionally retried on `RateLimited`, emitted per-package progress, and aborted on `NoCookies`.
And `AutoEnrollWorker` duplicated `BetaSyncWorker`'s wishlist auto-enroll without its rate-limit
spacing, filtering against a `slot_monitoring` SharedPreferences file that could silently drift
from the Room wishlist.

## Decision

**Remove the paid tier. Every feature ships in every build.**

- The `PremiumFeatures` interface, `NoOpPremiumFeatures`, `PremiumRequiredException`, and
  `ProUpgradeDialog` are deleted. Consumers inject their real collaborators directly
  (`WishlistDao`, `SyncScheduler`, `EnrollmentHistoryStore`, `AutoEnrollService`) rather than
  routing through a capability interface. There is no `isPremium`, no `isProBuild`, and no
  replacement flag — **the absence of a gating flag is the point**, and reintroducing one to make a
  feature conditional would re-create the failure in Context §2.
- Of `:premium`'s nine source files, one (`EnrollmentHistoryStore`) moved into `core`. The rest
  were deleted as redundant or superseded, and the private repo is archived rather than deleted so
  the billing scaffolding stays recoverable from history.
- **The `tier` flavor dimension becomes `channel`: `free`/`pro` → `fdroid`/`play`.** The axis is now
  purely *which third-party SDKs the build is allowed to link*. `fdroid` links neither analytics SDK
  nor Play Billing; `play` adds opt-in Sentry/PostHog and the in-app tip jar. Both build from this
  repository alone, so fork PRs now compile both.
- **Donations replace the subscription**, on the same Hilt module-replacement pattern the analytics
  split already used: `DonationManager` is an SDK-free interface in `core`, bound to
  `NoOpDonationManager` on `fdroid` and `PlayDonationManager` on `play`. Tips are one-time
  **consumable** products, consumed immediately — nothing in the app reads purchase state, because
  a tip unlocks nothing. External funding links (GitHub Sponsors, Ko-fi) show in every build.

Two defects that the removal would otherwise have exposed are fixed in the same change:

- `BetaRepository.doSyncWishlist` now clears `notifiedAt` when an item leaves `OPEN`. Carrying the
  stamp forward unconditionally meant an `OPEN → FULL → OPEN` wishlist item was announced once and
  then silently never again. `AutoEnrollWorker`'s status diff had masked this; deleting it made the
  fix a prerequisite, not an improvement. `beta_status` gets the same property from its
  `previousStatus` transition check in `BetaDao.getSlotOpenedBetas`; the `wishlist` table has no
  `previousStatus` column, so the stamp itself carries the state.
- `WishlistViewModel`'s add/remove wrote through `PremiumFeatures`, whose free binding was a no-op.
  It was unreachable in the free flavor only because the route was unregistered. Writes now go to
  `WishlistDao` directly.

## Consequences

- **Any feature can be built for everyone.** Widening a capability no longer means widening a
  published interface, and there is no second implementation to keep in sync. The hand-maintained
  `PremiumFeatures` mirror stub in the private repo — a documented source of drift that only failed
  at runtime link time — is gone.
- **Revenue is now voluntary and will be materially smaller.** This was understood and accepted
  when the decision was made: donations for a niche developer utility do not replace subscription
  revenue. The decision rests on Context §1–§3, not on donations performing well. Judging this ADR
  by donation income is judging it against a claim it never made.
- **Reintroducing a paid tier is expensive again**, and deliberately so. It would mean a new
  capability interface, a new flavor axis or module split, and a fresh audit of every screen for
  dead-end upsells.
- **The F-Droid build's cleanliness now rests on one guard.**
  `:app:verifyFdroidFlavorIsClean` walks the resolved `fdroidRelease` runtime graph and fails on
  `io.sentry`, `com.posthog`, or `com.android.billingclient`. Billing is on that list *because*
  `PlayDonationManager` lives in `app/src/play` — a well-meaning move of that class into `core`
  would be caught by the build rather than by a reviewer.
- **CI got simpler and stricter.** No token, no private-repo checkout, no conditional pro steps —
  and `release.yml`'s premium checkout was unconditional, so this was load-bearing, not cosmetic.
- ADR-0008's remark that "in-app batch is a pro feature" is now historical. ADRs are immutable, so
  it stands as written; this record supersedes that reading.

## Enforced by

- [app/build.gradle.kts](../../app/build.gradle.kts) — `flavorDimensions "channel"`,
  `playImplementation`, and the `verifyFdroidFlavorIsClean` guard
- [core/.../donation/DonationManager.kt](../../core/src/main/java/com/betamuncher/app/donation/DonationManager.kt)
  — SDK-free interface; no member exposes entitlement
- [core/.../data/repository/BetaRepository.kt](../../core/src/main/java/com/betamuncher/app/data/repository/BetaRepository.kt)
  — the `notifiedAt` reset, covered by `BetaRepositoryTest`
- [core/.../worker/BetaSyncWorker.kt](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt)
  — the single auto-enroll path, covered by `BetaSyncWorkerTest`
- [settings.gradle.kts](../../settings.gradle.kts) — no optional module inclusion remains
