# ADR-0013: Login lands off the beta surface and proves the session before trusting it

**Status:** Accepted — refines [ADR-0011](0011-webview-as-sole-login-surface.md); amended by
[ADR-0015](0015-login-starts-on-the-play-proof-page.md), which replaces the `EmbeddedSetup` start page

> **Amended 2026-10-26:** `PLAY_VERIFY_URL` now asks for the English page (`?hl=en`), and the URLs,
> page script and decoder moved from `LoginScreen.kt` to `LoginPageProof.kt`. The decision is
> unchanged.

## Context

Two defects in the WebView login flow, reported from the field.

**1. The login landing page was a beta-testing page.**
`https://play.google.com/apps/testing/com.google.android.gms` was used as the sign-in probe. That
URL is not a neutral auth surface — it is the exact page shape `BetaHtmlParser` exists to interpret.
Consequences:

- The sign-in screen rendered "become a tester" / "testing program" copy, i.e. the strings the
  parser keys on, on the one surface where beta status is meaningless.
- It put a **live enroll button for Google Play Services** in front of a user who was only trying to
  sign in. One tap and they had joined a GMS beta.

**2. Login and beta-checking disagreed on what "authenticated" means.**
Login declared success from a URL prefix (`play.google.com`) plus the mere *presence* of auth-cookie
names. Both signals lie:

- Google sets SID-family cookies during partial, pending-2FA, and expired sessions. Name presence
  is not proof of a usable session.
- Play serves a **sign-in interstitial at HTTP 200 on the requested URL**. This is documented in
  `BetaHtmlParser.isSignInPage`'s own comment and is why that check reads page text, not the URL.

So login could save a half-session, hand off to Home, and have `BetaChecker` immediately reject it —
`AuthenticationRequiredException` → `NeedAuth` → back to Login. A sign-in loop, with the user
re-authenticating forever. Login was the weaker of two competing authorities, and it never consulted
the stronger one.

## Research

Before choosing a replacement URL, the options were checked against how Google actually treats
embedded WebViews:

- **`accounts.google.com/o/oauth2/...` and `ServiceLogin?service=…`** — refused. Google blocks its
  OAuth authorization endpoint in embedded WebViews (`disallowed_useragent`, enforced from
  2021-09-30 and tightened 2023-07-24). A `ServiceLogin` landing was an early candidate here and
  would have been strictly worse than the bug it replaced.
- **`accounts.google.com/EmbeddedSetup`** — the interactive sign-in surface Android's own device
  provisioning uses, and not an OAuth endpoint. It is what microG and Aurora Store rely on for
  precisely this constraint. Aurora Store's `GoogleLoginScreen` loads exactly this URL and keys
  completion on a **specific cookie's presence**, never on a URL prefix — the same correction
  needed here.

## Decision

**Land off the beta surface, then prove the session against Play before saving it.**

- `LOGIN_START_URL = https://accounts.google.com/EmbeddedSetup` — no beta copy, no enroll button,
  and the one flow that still completes inside a WebView.
- `PLAY_VERIFY_URL = https://play.google.com/store/account?hl=en` — a neutral Play page used only
  to confirm the session works. Deliberately not a beta page. `hl=en` because `isSignInPage` relies
  largely on English copy: a non-English account was served a localized interstitial, one without
  the `identifierId` field read as "not a sign-in page", and a session `BetaChecker` then rejected
  could be saved — the very loop this record closes. The beta checks ask for English for the same
  reason ([ADR-0002](0002-play-html-scraping-with-user-session.md)), so both halves of the shared
  predicate see the language it was written for. The query does not disturb the host checks:
  `PAGE_HTML_JS` compares `location.hostname`, and `loginUrlHost` stops at the path.
- Completion is two-phase:
  1. Auth cookies appear → navigate **once** to `PLAY_VERIFY_URL`.
  2. On `play.google.com`, read the rendered document via `evaluateJavascript` and require
     `!BetaHtmlParser.isSignInPage(html)` before saving.
- `decodeJsStringLiteral` unwraps the JSON literal `evaluateJavascript` returns, handling the
  escapes (`\"`, `\\`, `\n`, `\t`) the parser does not already normalize itself.
- On failure the WebView is left where it is so the user can finish 2FA, consent, or account
  selection; the existing 1.5 s poll re-checks.

**Login's success condition is now the same condition `BetaChecker` applies.** That is the property
that closes the loop, and it is why the parser — not the URL — is the authority.

## Consequences

- The sign-in loop is structurally impossible: a session that `BetaChecker` would reject cannot be
  saved in the first place, because the same predicate gates both.
- Accidental GMS beta enrollment during sign-in is gone.
- Login now costs one extra navigation. Worth it — the alternative is a session that fails later,
  further from the cause.
- **New coupling: login depends on `BetaHtmlParser`.** Weakening `isSignInPage` now weakens login
  too. That is the intended direction (one authority, not two), but it must stay deliberate — the
  parser's sign-in markers are load-bearing in two places now, not one.
- `EmbeddedSetup` is undocumented and Google changes it. Aurora Store's issue tracker shows periodic
  breakage of exactly this flow. If login breaks after a Google change, this URL is the first
  suspect.
- **Not verified on a device.** Build, lint, and 213 unit tests pass, but the flow depends on live
  Google behavior that cannot be exercised from CI. `EmbeddedSetup` requires an "I agree" tap, and
  whether `store/account` reliably prompts sign-in for a signed-out user needs a real run.

## Enforced by

- [core/.../ui/screen/login/LoginPageProof.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginPageProof.kt) — `LOGIN_START_URL`, `PLAY_VERIFY_URL`, `PAGE_HTML_JS`, `decodeJsStringLiteral`
- [core/.../ui/screen/login/LoginScreen.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginScreen.kt) — two-phase completion
- [core/.../data/remote/BetaHtmlParser.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaHtmlParser.kt) — `isSignInPage`, the shared authority
- `core/src/test/.../LoginPageProofTest.kt` — decoding, plus the URL invariants (no `apps/testing`,
  no blocked OAuth endpoint) that the reported bug violated, and the English verify request leaving
  the host checks intact
- [SECURITY.md](../../SECURITY.md#sign-in-surface) — the operational statement of the same
  mitigations, and the accepted residual risk
