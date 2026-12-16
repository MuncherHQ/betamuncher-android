# ADR-0008: Enrollment reserves under a mutex but performs I/O unlocked

**Status:** Accepted

> The Consequence that "in-app batch is a pro feature" (and the Context mention of "(pro)
> background auto-enrollment") is historical. [ADR-0012](0012-retire-the-paywall.md) removed the
> paid tier; every build ships in-app batch enroll and auto-enroll. The mutex and rate-limit design
> in this record remains current.

> **Amended 2026-10-26:** Only a redirect to Google sign-in (or a sign-in page) yields
> `NoCookies`; any other redirect is an `Error` that keeps the session. Requests are pinned to
> English, and "Enroll all" is offered only while in-app enrollment is on. The decision is
> unchanged.

> **Amended 2026-12-16:** The POST now submits the form on the page. The earlier `f.req` payload and
> `X-CSRFToken` header were never observed on Play and could not work. The mutex and rate-limit
> decision is unchanged.

## Context

Enrollment is the app's only *write* against Google Play, and it has three concurrent callers: a
user tapping enroll, the "enroll all" batch loop, and (pro) background auto-enrollment when a slot
opens. Unlike status checks, a mistake here has an effect on the user's actual Play account.

Two hazards:

1. **Concurrency.** Overlapping enroll/leave calls for the same package interleave a CSRF
   token fetch with a POST, and can produce a request signed with a token from a different page
   load.
2. **Rate.** Hammering Play with enrollment POSTs is exactly the behavior that gets a session
   flagged.

The naive fix — hold a mutex across the whole operation — introduces a worse problem: a user's
manual tap would block behind a background auto-enroll's in-flight network round-trip, so the UI
appears frozen for reasons the user cannot see.

## Decision

Guard only the **rate-limit reservation** with the mutex; run the network round-trips unlocked.

- `mutex.withLock { }` covers just the check-and-stamp of `lastActionTime`. Callers that lose the
  race get `EnrollmentResult.RateLimited` immediately instead of queueing.
- Rate limit is one action per `RATE_LIMIT_MS` = 5 s, enforced in the service — the single
  chokepoint every caller passes through.
- Callers space themselves by `MIN_ACTION_SPACING_MS` (`HomeViewModel` batch loop,
  `BetaSyncWorker`'s `lastAutoEnrollAt`) to clear the window, so a batch does not burn most of its
  attempts on self-inflicted `RateLimited`. Callers still retry once after
  `RATE_LIMIT_RETRY_BACKOFF_MS` as a safety net against clock granularity.
- **All three constants are derived from `RATE_LIMIT_MS` in `BetaEnrollmentService`.** They were
  once independent literals in three files, which meant raising the service limit alone turned
  every batch enrollment into a cascade of rate-limit failures. Callers must never reintroduce a
  local copy.
- Enrollment is a two-step form flow: `GET /apps/testing/{package}` → find the page's own join or
  leave form (`BetaActionForms`) → POST its hidden fields to its action, followed by a verification
  GET that must show the requested state. All of them use
  the same `followRedirects(false)` client and derive from one English-pinned page request (`hl=en`
  plus `Accept-Language`), because verification parses the page. Session expiry surfaces as a
  redirect rather than being followed into a sign-in page, but **only Google sign-in ends the
  session**: a redirect to it (`PlayRedirects.isSignIn`, shared with `BetaChecker`), a final URL on
  it, or a sign-in page clears the cookie store and yields `EnrollmentResult.NoCookies`. Any other
  redirect on the page or verification GET — the `/sorry/` page Google throttles with, an unknown
  target, no `Location` — is an `Error` that leaves a still-valid session alone, and the POST
  accepts a redirect only back to the same beta page.
- Every response is read through `peekBody(MAX_RESPONSE_BYTES)` (2 MiB), as in
  [ADR-0006](0006-beta-check-resilience-and-rate-limiting.md).
- Package names are validated before the URL is built.
- Outcomes are a sealed result type (`Success`, `RateLimited`, `NoCookies`, `Error`) rather than
  exceptions, because every one of them is a state the UI must render differently.

## Consequences

- A manual enroll is never blocked by background work; the worst case is an immediate
  `RateLimited` the UI can explain.
- Tuning the rate limit is now a one-line change to `RATE_LIMIT_MS`; caller spacing follows
  automatically. `BetaEnrollmentServiceTest` asserts the ordering of the three constants, so
  breaking the derivation fails the build rather than degrading batch enrollment in the field.
- Because I/O is unlocked, two enrollments for *different* packages can genuinely overlap when
  spaced past the window. This is intended.
- "Enroll all" used to open browser pages in the free flavor because in-app batch was a pro
  feature ([ADR-0001](0001-open-core-module-split.md)). [ADR-0012](0012-retire-the-paywall.md)
  removed that gate; every build now uses this in-app path. The button is offered only while
  in-app enrollment is on, in list and grid views alike: with the setting off it opened one Play
  page per open beta back to back, so it is hidden instead.

## Enforced by

- [core/.../data/remote/BetaEnrollmentService.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaEnrollmentService.kt) — `RATE_LIMIT_MS` and derived constants, mutex scope
- [core/.../data/remote/BetaChecker.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaChecker.kt) — `PlayRedirects`, the sign-in predicate both share
- [core/.../ui/screen/home/HomeViewModel.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/home/HomeViewModel.kt) — `MIN_ACTION_SPACING_MS`
- [core/.../ui/screen/home/HomeSuccessContent.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/home/HomeSuccessContent.kt) — "Enroll all" only with in-app enrollment on
- [core/.../worker/BetaSyncWorker.kt](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt) — `lastAutoEnrollAt`
- `core/src/test/.../BetaEnrollmentServiceTest.kt`, `PlayRedirectsTest.kt`
