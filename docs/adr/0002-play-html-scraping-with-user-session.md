# ADR-0002: Detect betas by scraping Play with the user's own session

**Status:** Accepted

> **Amended 2026-10-26:** The User-Agent is no longer a fixed string; it is derived from the
> device's WebView at login, persisted, and reused by the checks. Requests are pinned to English,
> and only a redirect to Google sign-in (not any redirect) counts as a lost session. The decision is
> unchanged.

## Context

Google publishes no API for "does package X have an open beta program, and am I in it?" The only
surface that answers the question is the web page at `play.google.com/apps/testing/{package}`, and
its answer is personalized: the same URL renders differently for a signed-out visitor, an eligible
tester, an enrolled tester, and an account in an ineligible country.

Any approach that queries Play from a server we control would return the *server's* view, which is
not the user's view — enrollment state and eligibility would be wrong for everyone. Scraping is
therefore not a shortcut around an API; it is the only mechanism that can produce a correct answer.

## Decision

Perform beta detection **on-device**, authenticated with the user's own Google Play session
cookies, and parse the returned HTML.

- `BetaChecker` issues `GET /apps/testing/{package}` with the stored `Cookie` header and the
  `User-Agent` from `PlayHttpConstants`, so the WebView login and the OkHttp checks present
  identically. It is Chrome's reduced mobile User-Agent carrying the major version of the device's
  WebView, derived on the login path only and persisted, so background checks present exactly the
  User-Agent the session was created under without loading the WebView provider themselves.
- **Requests are pinned to English** (`hl=en` plus `Accept-Language`, the values in
  `BetaHtmlParser`'s companion). Every phrase the parser matches is English, and Play otherwise
  renders the account's language: a German or Japanese account would read `UNKNOWN` for every app,
  on every sync. A phrase in another language must revisit these values with it.
- `BetaHtmlParser` maps page text to `OPEN`, `ENROLLED`, `FULL`, `NONE`, `UNKNOWN`, decodes
  `\uXXXX` escapes, and extracts version and changelog.
- **Parse order is load-bearing:** ineligibility phrases ("app not available", "not eligible") are
  matched *before* open-beta phrases ("become a tester"). An ineligible page still contains the
  tester call-to-action, so the reverse order reports a beta the user can never join.
- Sign-in detection is deliberately strict. An authenticated beta page legitimately links to
  `accounts.google.com`; treating any such link as a sign-in page would log users out mid-scan.
  Auth failure is concluded only from a redirect to Google sign-in (`PlayRedirects.isSignIn`), a
  final URL on Google sign-in, or a page the parser classifies as `UNKNOWN` *and* `isSignInPage`.
  A redirect anywhere else, such as the `/sorry/` page Google throttles with, is not a sign-out
  ([ADR-0006](0006-beta-check-resilience-and-rate-limiting.md)).

Session cookies never leave the device. Nothing in the crowdsource upload path carries them.

## Consequences

- The app's correctness is coupled to Google's markup. A copy change on Play can silently flip
  statuses, which is why `BetaHtmlParser` has the densest test coverage in the repo and why
  `UNKNOWN` is treated as a first-class state rather than an error.
- Users must trust the app with a Google session. That trust is what makes the login, cookie, and
  sync code non-negotiably open source (see [ADR-0001](0001-open-core-module-split.md)).
- Scanning cost scales with installed-app count (user apps plus preinstalled apps Play has
  updated) and is bounded by client-side pacing
  (see [ADR-0006](0006-beta-check-resilience-and-rate-limiting.md)).
- Google could change the page or block the pattern at any time. There is no fallback source; the
  crowdsourced directory partially hedges this by preserving discovered betas server-side.

## Enforced by

- [core/.../data/remote/BetaChecker.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaChecker.kt)
- [core/.../data/remote/BetaHtmlParser.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaHtmlParser.kt)
- [core/.../data/remote/PlayHttpConstants.kt](../../core/src/main/java/com/betamuncher/app/data/remote/PlayHttpConstants.kt)
- `core/src/test/.../BetaHtmlParserTest.kt`, `BetaCheckerTest.kt`, `PlayRedirectsTest.kt`,
  `PlayHttpConstantsTest.kt`
