# ADR-0014: External funding links ship on F-Droid only

**Status:** Accepted

**Amends:** [ADR-0012](0012-retire-the-paywall.md) — one clause of its Decision, not the decision to
retire the paywall. 0012 remains `Accepted`; this follows the precedent 0012 itself set when it
superseded a single remark in [ADR-0008](0008-enrollment-serialization-and-rate-limits.md) without
reopening it.

## Context

[ADR-0012](0012-retire-the-paywall.md) replaced the subscription with donations and decided that
"**External funding links (GitHub Sponsors, Ko-fi) show in every build**." That clause was written
without checking Google Play's Payments policy, and it does not survive the check.

1. **The policy exempts only *tax-exempt* donations.** Google Play requires Play Billing for in-app
   purchases of digital content, and its exemption list covers "peer-to-peer payments, online
   auctions, and tax exempt donations." A voluntary tip to an individual developer is not a
   tax-exempt donation. Being open source does not make it one.

2. **There is direct precedent, in an app of exactly this shape.** StreetComplete — open source,
   distributed on both F-Droid and Google Play — was *rejected* for in-app links to its project
   homepage, **because that page listed Patreon, Liberapay and GitHub Sponsors**. The maintainer had
   to remove the links; open-source status did not qualify the project for the non-profit exemption.
   Note what was actually flagged: not a payment button, a *link to a page that mentioned funding*.
   The surface is wider than it first appears.

3. **The post-*Epic v. Google* linking programs do not obviously rescue it.** External Content
   Links, Alternative Billing and External Payments exist, but they require enrollment, and from
   1 October 2026 enrolled developers must report transactions and pay service fees. Google's notice
   also cites a 22 July 2026 enrollment deadline. Even if enrollment were open, accepting reporting
   obligations and fees to collect voluntary tips inverts the point of asking for them.

The in-app tip jar is unaffected and needs no change: one-time consumable products through Play
Billing are compliant by construction, which is why 0012's choice of consumables holds up.

What forced a decision now rather than at review time is that the risk is asymmetric. Being wrong
costs a rejection — or a removal after launch — and the fix costs one flavor source set.

## Decision

**The Play build ships no external funding links. F-Droid keeps them.**

- `DonationManager` gains `val externalLinks: List<DonationLink>` — a plain property, not a `Flow`,
  because the channel an APK was built for cannot change while it runs. The F-Droid binding serves
  the configured links; `PlayDonationManager` returns `emptyList()`.
- **The URLs move out of `core` into `app/src/fdroid`.** This is the enforcement, and it is why the
  change is not merely a UI condition: the Play variant cannot reference a class that exists only in
  the F-Droid source set, so the funding URLs are absent from the Play APK by compile-time
  construction. A well-meaning move of `DonationLinks` back into `core/` fails the build rather than
  quietly reaching the Play Store — the same property `:app:verifyFdroidFlavorIsClean` gives the SDK
  boundary, obtained here for free from source-set isolation.
- `NoOpDonationManager` becomes `ExternalLinksDonationManager`. It is still a no-op for *tipping*,
  but it now serves the F-Droid build's only funding route, and a name saying it does nothing would
  be actively misleading.
- **No gating flag.** There is no `isPlay`, no `isFdroid`, no `channel` check in `core`. ADR-0012's
  central invariant stands: the flavor axis is expressed through Hilt bindings, and `SettingsScreen`
  renders whatever list it is handed without knowing which build it is in.
- When both the link list and the tip tiers are empty — an unconfigured Play build — the support
  section is **omitted entirely, header included**, rather than rendered empty.

## Consequences

- **The `channel` axis now carries a policy distinction, not only SDK linkage.** ADR-0012 §Decision
  described the axis as "purely *which third-party SDKs the build is allowed to link*". That is no
  longer the whole truth: `fdroid` and `play` now also differ in what store policy permits them to
  show. This is a real widening of the axis's meaning and is recorded rather than glossed, because
  the next person reasoning about what may differ per flavor needs to know the rule is "SDKs **and**
  store policy", not just SDKs.
- **F-Droid users get a funding route that Play users do not.** Accepted: the Play build has the tip
  jar, which F-Droid cannot have. Neither channel is short of a *feature* — this is not the
  Context §2 failure 0012 was written to prevent, where Play users got strictly less function.
- **Play donation revenue is now gated on Play Console products existing.** Until the consumables in
  `DONATION_PRODUCT_IDS` are configured, the Play build offers no funding route at all. That is the
  intended failure mode: no route is better than a rejected listing.
- **The link surface must stay audited, not just the links.** Per Context §2 it was a *homepage* link
  that was flagged. The app currently opens only `betamuncher.com/privacy` and `/terms` — never the
  site root — from Settings and from the pre-login screens. If either page grows a funding mention,
  or links to a root that has one, the Play build inherits this problem through a link that looks
  innocuous. There is no automated guard for that; it is off-repo.
- **Reversing this needs a new ADR**, and evidence that Play's position has actually changed —
  ideally enrollment in the External Content Links program rather than a reading of the policy text.

## Enforced by

- [app/src/fdroid/.../donation/DonationLinks.kt](../../app/src/fdroid/java/com/betamuncher/app/donation/DonationLinks.kt)
  — the URLs, in a flavor source set the Play variant cannot compile against
- [app/src/fdroid/.../di/DonationModule.kt](../../app/src/fdroid/java/com/betamuncher/app/di/DonationModule.kt)
  — the only place the links enter the Hilt graph
- [app/src/play/.../donation/PlayDonationManager.kt](../../app/src/play/java/com/betamuncher/app/donation/PlayDonationManager.kt)
  — `externalLinks` is `emptyList()`
- [core/.../donation/DonationManager.kt](../../core/src/main/java/com/betamuncher/app/donation/DonationManager.kt)
  — the contract; no member exposes the channel
- `ExternalLinksDonationManagerTest`, and the pass-through case in `SettingsViewModelTest`
