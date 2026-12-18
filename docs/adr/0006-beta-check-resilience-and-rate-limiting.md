# ADR-0006: Transient check failures must not overwrite known status

**Status:** Accepted

> **Amended 2026-10-26:** "Not an answer" now covers every non-2xx response other than 404 and
> every redirect that is not a sign-in, not only I/O failures. A lost session needs a redirect to
> Google sign-in; a 429 or a `/sorry/` redirect stops the batch. Pacing has one definition, requests
> ask for English, and a background sync that loses its session reminds the user instead of
> retrying. The decision is unchanged.

## Context

A background sync checks every installed app against Play ([ADR-0002](0002-play-html-scraping-with-user-session.md)).
On a phone with 150 apps that is 150 requests against an endpoint that owes us nothing, run on a
network that may drop mid-scan.

Three failure modes have to be distinguished, and collapsing them is what causes user-visible bugs:

1. **"Play says there is no beta"** — a real, cacheable answer (`NONE`).
2. **"The page did not parse"** — a real but unreliable answer (`UNKNOWN`); the app genuinely does
   not know.
3. **"The request got no answer"** — connectivity blip, timeout, DNS, or a response that is not a
   beta page at all: a 403, a 5xx, a 429, a redirect anywhere but sign-in. This is *not* an answer.

If (3) is mapped to `UNKNOWN`, the caller persists it, and a subway ride silently erases every
known `OPEN` status on the device — including the ones that drive slot-opening notifications. An
error page handed to the parser does the same: it comes out `UNKNOWN`, and a throttled scan wipes
every opening it had found.

## Decision

Model transient failure as a distinct exception, and pace the scan.

- Anything that is not an answer throws `BetaCheckUnavailableException`, which the batch loop
  catches and **skips**, leaving the cached row untouched: an I/O failure, any status outside 2xx
  other than 404, and a redirect that is not a sign-in or carries no `Location`. **Only a parsed
  2xx page or a 404 (`NONE`) can write a status**; an error page is never handed to the parser.
- **Rate limiting stops the batch.** A 429, or a redirect to Google's `/sorry/` page, throws
  `BetaCheckRateLimitedException`, a subtype of the unavailable exception. The batch stops at the
  first one and keeps what it has, because once Play is throttling every further request only
  deepens the block. Packages never reached are simply absent from the result, so their cached rows
  survive like any other unavailable package's.
- `UNKNOWN` is persisted but never cached: `BetaRepository` rechecks `UNKNOWN` packages on every
  sync, while known statuses are cached for `CACHE_MAX_AGE` (6 hours). A parse failure thus
  self-heals on the next run instead of sticking for six hours.
- Auth failures are separate again: only a redirect whose target is Google sign-in
  (`PlayRedirects.isSignIn` — `accounts.google.com`, or an `/accounts` or `ServiceLogin` path on a
  Google host), a final URL on sign-in, or an `UNKNOWN` page that `isSignInPage` recognizes clears
  the cookie store and throws `AuthenticationRequiredException`, which surfaces as
  `HomeUiState.NeedAuth` and routes to login. In `BetaSyncWorker` it ends the run with
  `Result.failure()` and no retry, since the cookies are already gone, and posts a one-time
  sign-in reminder. `BetaEnrollmentService` shares `PlayRedirects`, so a check and an enrollment
  never disagree about whether the same redirect ended the session. The `play` OkHttp client sets
  `followRedirects(false)` precisely so a redirect's target is observable rather than being
  followed into whatever page it names.
- Responses are read through `peekBody(MAX_RESPONSE_BYTES)` — a 2 MiB ceiling. An unbounded
  `body.string()` on a hostile or malfunctioning response could OOM the sync worker; a Play beta
  page is orders of magnitude below the cap.
- Consecutive requests are spaced by a random 200–500 ms, defined once in
  `BetaChecker.paceRequests()` and applied by the single batch loop the installed-app scan and the
  wishlist share. Jitter, not a fixed delay, so many installs do not produce a synchronized request
  pattern. One loop means the wishlist path cannot keep requesting after the scan has stopped.
- Requests ask for English (`hl=en` plus `Accept-Language`;
  [ADR-0002](0002-play-html-scraping-with-user-session.md)). A localized page parses `UNKNOWN`,
  which is never cached, so without the pin a non-English account rescans its whole list every sync.
- Package names are validated before use in a URL (`PackageNameValidator`: ≤255 chars, at least two
  `[a-zA-Z][a-zA-Z0-9_]*` segments), so an untrusted label from `PackageManager` cannot shape the
  request path.
- App icons load on `Dispatchers.IO.limitedParallelism(4)` so scrolling a large list cannot spawn
  hundreds of concurrent Binder IPCs.

## Consequences

- A failed sync is a no-op rather than a regression. This is the single most important property of
  the scan loop.
- A throttled scan ends early and leaves the rest of the list stale for the next run, rather than
  pushing deeper into the block. A session lost in the background ends that run outright; retrying
  cannot succeed with cleared cookies, and silence would stop alerts until the app is next opened.
- Callers must handle three outcome classes, not two. New call sites that catch a broad `Exception`
  around `checkBeta*` reintroduce the erasure bug.
- A full scan on a large device takes minutes by construction. Sync is a background concern
  ([BetaSyncWorker](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt)), and the
  UI must never block on it.
- The 6-hour TTL means a beta that opens and fills within one window is missed entirely. Betas on
  the user's Watchlist are the exception: while full they use a 30-minute TTL and an hourly run
  (`BetaRepository.syncWatched`). It is per app and opt-in so the extra Play requests stay few.

## Enforced by

- [core/.../data/remote/BetaChecker.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaChecker.kt) — `PlayRedirects`, `paceRequests()`, the exception split
- [core/.../worker/BetaSyncWorker.kt](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt) — no retry on a lost session, the sign-in reminder
- [core/.../data/repository/BetaRepository.kt](../../core/src/main/java/com/betamuncher/app/data/repository/BetaRepository.kt) — `CACHE_MAX_AGE`, `UNKNOWN` recheck
- [core/.../util/PackageNameValidator.kt](../../core/src/main/java/com/betamuncher/app/util/PackageNameValidator.kt)
- [core/.../util/IconLoadDispatcher.kt](../../core/src/main/java/com/betamuncher/app/util/IconLoadDispatcher.kt)
- `core/src/test/.../BetaCheckerTest.kt`, `PlayRedirectsTest.kt`, `BetaSyncWorkerTest.kt`
