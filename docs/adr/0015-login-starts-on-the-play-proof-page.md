# ADR-0015: Login starts on the Play proof page, not EmbeddedSetup

**Status:** Accepted — amends [ADR-0013](0013-login-lands-off-the-beta-surface.md) (start page only)

## Context

[ADR-0013](0013-login-lands-off-the-beta-surface.md) started sign-in at
`accounts.google.com/EmbeddedSetup` and noted that this had not been tried on a device. In 0.1.0, the
first build anyone signed in to, it hung: after the password, 2-step prompt and "I agree", the
progress bar kept moving and nothing else happened
([issue #10](https://github.com/MuncherHQ/betamuncher-android/issues/10)).

`EmbeddedSetup` is Android's device-setup flow. It finishes by setting a one-time `oauth_token`
cookie, which the caller is expected to exchange for a device token, and then leaves a loading page
up. That suits microG and Aurora Store, which make that exchange. BetaMuncher needs a **web session**,
and this flow does not create one: opening `PLAY_VERIFY_URL` afterwards showed Google's sign-in form
again, asking for the email from the start.

ADR-0013 also rejected `ServiceLogin` as refused in WebViews. That holds for the OAuth authorization
endpoint. It does not hold for the ordinary web sign-in Play redirects to: on 2026-12-16 a full
sign-in there, inside this app's WebView on an Android tablet, succeeded and the beta scan ran.

The same sign-in passed through `accounts.google.com.tr`. Google sets session cookies on the
account's country domain with a main-frame redirect, and the origin allowlist held only two country
domains.

## Decision

- `LOGIN_START_URL` **is** `PLAY_VERIFY_URL`. Signed out, Play redirects to Google's web sign-in with
  a `continue` back to the same page, so a finished sign-in arrives at the proof page by itself.
- Everything else in ADR-0013 stands: never a beta page, and no session is saved until the rendered
  Play page passes `!BetaHtmlParser.isSignInPage(html)`.
- The allowlist holds every domain Google publishes at <https://www.google.com/supported_domains>,
  listed one by one. A `google.*` pattern was rejected because it would accept names Google does not
  own.

## Consequences

- The WebView's User-Agent matters more. Google can refuse web sign-in in browsers it considers
  embedded, and `PlayHttpConstants.USER_AGENT` carries no WebView markers. If sign-in starts failing
  with "This browser or app may not be secure", look there first.
- A new Google country domain needs an allowlist update. Until then, sign-in in that country can stop
  at a refused redirect. If that shows the blocked-page screen, the "Finished signing in? Continue"
  button is hidden and its only way on is to start sign-in again, so the allowlist is the fix.
- Any change to the start page needs a real sign-in on a device before release. CI cannot do it, and
  skipping it is how 0.1.0 shipped with a sign-in that could not finish.

## Enforced by

- [core/.../ui/screen/login/LoginPageProof.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginPageProof.kt) — `LOGIN_START_URL`
- [core/.../ui/screen/login/LoginUrlPolicy.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginUrlPolicy.kt) — the allowlist
- `core/src/test/.../LoginPageProofTest.kt`, `LoginOriginAllowlistTest.kt`
