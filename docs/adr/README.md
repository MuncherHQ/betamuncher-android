# Architecture Decision Records

This directory records the architectural decisions behind BetaMuncher Android — the choices that
are expensive to reverse, that a reader cannot infer from the code, or that look wrong until you
know what they are defending against.

## Format

Each record is a numbered Markdown file using a lightweight MADR structure:

| Section | Purpose |
| --- | --- |
| **Status** | `Accepted`, `Accepted — amended by ADR-NNNN`, `Superseded by ADR-NNNN`, or `Deprecated` |
| **Context** | The forces in play — constraints, failure modes, prior incidents |
| **Decision** | What was chosen, stated in the active voice |
| **Consequences** | What this buys, what it costs, what it forbids |
| **Enforced by** | The files/tests that hold the decision in place |

## Conventions

- An accepted ADR's **decision is immutable**. To reverse it, write a new ADR and mark the old one
  `Superseded by ADR-NNNN`. To change a clause of the decision without reopening the rest, write a
  new ADR that **Amends** the prior one; the prior ADR stays `Accepted` with a forward pointer.
- **Facts that drift under an unchanged decision** — a renamed class or file, a constant's value, a
  mechanism refined in service of the same decision — are corrected in place, so the record does
  not send readers to code that no longer exists. Add a dated `> **Amended YYYY-MM-DD:**` banner
  under the Status line saying what changed; git history keeps the original wording. Superseded
  ADRs are history and are never amended in place.
- Number sequentially. Never reuse a number.
- If a code comment explains *why*, and the reason outlives the function it sits in, it belongs
  here — link the ADR from the comment rather than duplicating prose.

## Index

| # | Title | Status |
| --- | --- | --- |
| [0001](0001-open-core-module-split.md) | Open-core split via Hilt module replacement | Superseded by 0012 |
| [0002](0002-play-html-scraping-with-user-session.md) | Detect betas by scraping Play with the user's own session | Accepted |
| [0003](0003-custom-tabs-primary-webview-fallback-login.md) | Custom Tabs as primary login, WebView as fallback | Superseded by 0011 |
| [0004](0004-encrypted-store-isolation-and-recovery.md) | Per-secret keystore aliases with recover-once, fail-closed access | Accepted |
| [0005](0005-per-device-hmac-sync-signing.md) | Per-device HMAC signing instead of a shipped shared secret | Accepted |
| [0006](0006-beta-check-resilience-and-rate-limiting.md) | Transient check failures must not overwrite known status | Accepted |
| [0007](0007-single-transaction-sync-with-fresh-reads.md) | Sync writes in one transaction over re-read state | Accepted |
| [0008](0008-enrollment-serialization-and-rate-limits.md) | Enrollment reserves under a mutex but performs I/O unlocked | Accepted |
| [0009](0009-room-plus-datastore-persistence-split.md) | Room for entities, Preferences DataStore for settings | Accepted |
| [0010](0010-platform-baseline-and-release-shrinking.md) | minSdk 26 baseline and R8 on release builds | Accepted |
| [0011](0011-webview-as-sole-login-surface.md) | WebView is the only login surface | Accepted |
| [0012](0012-retire-the-paywall.md) | Retire the paywall; flavors are distribution channels, not tiers | Accepted — amended by 0014 |
| [0013](0013-login-lands-off-the-beta-surface.md) | Login lands off the beta surface and proves the session before trusting it | Accepted — amended by 0015 |
| [0014](0014-funding-links-are-fdroid-only.md) | External funding links ship on F-Droid only | Accepted |
| [0015](0015-login-starts-on-the-play-proof-page.md) | Login starts on the Play proof page, not EmbeddedSetup | Accepted |

## Decisions documented elsewhere

These are already covered in depth and are deliberately **not** duplicated as ADRs. Treat the
linked document as authoritative:

| Decision | Authoritative source |
| --- | --- |
| Backend-only, CA-root-key certificate pinning (never pin Google hosts, a leaf, or an intermediate) | [SECURITY.md](../../SECURITY.md#backend-certificate-pinning) |
| Crowdsource data minimization and `QUERY_ALL_PACKAGES` justification | [SECURITY.md](../../SECURITY.md#query_all_packages) |
| Debug-only demo mode confined by source set | [SECURITY.md](../../SECURITY.md#developer-demo-mode) |
| Flavor-bound analytics with no SDK on the F-Droid classpath | [CLAUDE.md](../../CLAUDE.md#analytics) |
| External funding links are F-Droid-only (Play policy) | [ADR-0014](0014-funding-links-are-fdroid-only.md) |
