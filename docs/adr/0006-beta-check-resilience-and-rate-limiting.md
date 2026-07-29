# ADR-0006: Transient check failures must not overwrite known status

**Status:** Accepted

## Context

A background sync checks every installed app against Play ([ADR-0002](0002-play-html-scraping-with-user-session.md)).
On a phone with 150 apps that is 150 requests against an endpoint that owes us nothing, run on a
network that may drop mid-scan.

Three failure modes have to be distinguished, and collapsing them is what causes user-visible bugs:

1. **"Play says there is no beta"** — a real, cacheable answer (`NONE`).
2. **"The page did not parse"** — a real but unreliable answer (`UNKNOWN`); the app genuinely does
   not know.
3. **"The request never landed"** — connectivity blip, timeout, DNS. This is *not* an answer.

If (3) is mapped to `UNKNOWN`, the caller persists it, and a subway ride silently erases every
known `OPEN` status on the device — including the ones that drive slot-opening notifications.

## Decision

Model transient failure as a distinct exception, and pace the scan.

- I/O failures throw `BetaCheckUnavailableException`, which the batch loops catch and **skip**,
  leaving the cached row untouched. Only a parsed response can write a status.
- `UNKNOWN` is persisted but never cached: `BetaRepository` rechecks `UNKNOWN` packages on every
  sync, while known statuses are cached for `CACHE_MAX_AGE` (6 hours). A parse failure thus
  self-heals on the next run instead of sticking for six hours.
- Auth failures are separate again: a redirect (301–303), a final URL on `accounts.google.com`, or
  an `UNKNOWN` page that `isSignInPage` recognizes clears the cookie store and throws
  `AuthenticationRequiredException`, which surfaces as `HomeUiState.NeedAuth` and routes to login.
  The `play` OkHttp client sets `followRedirects(false)` precisely so expiry is observable as a
  redirect rather than being followed into a sign-in page.
- Responses are read through `peekBody(MAX_RESPONSE_BYTES)` — a 2 MiB ceiling. An unbounded
  `body.string()` on a hostile or malfunctioning response could OOM the sync worker; a Play beta
  page is orders of magnitude below the cap.
- Batches sleep a random 200–500 ms between packages. Jitter, not a fixed delay, so many installs
  do not produce a synchronized request pattern.
- Package names are validated before use in a URL (`PackageNameValidator`: ≤255 chars, at least two
  `[a-zA-Z][a-zA-Z0-9_]*` segments), so an untrusted label from `PackageManager` cannot shape the
  request path.
- App icons load on `Dispatchers.IO.limitedParallelism(4)` so scrolling a large list cannot spawn
  hundreds of concurrent Binder IPCs.

## Consequences

- A failed sync is a no-op rather than a regression. This is the single most important property of
  the scan loop.
- Callers must handle three outcome classes, not two. New call sites that catch a broad `Exception`
  around `checkBeta*` reintroduce the erasure bug.
- A full scan on a large device takes minutes by construction. Sync is a background concern
  ([BetaSyncWorker](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt)), and the
  UI must never block on it.
- The 6-hour TTL means a beta that opens and fills within one window is missed entirely.

## Enforced by

- [core/.../data/remote/BetaChecker.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaChecker.kt)
- [core/.../data/repository/BetaRepository.kt](../../core/src/main/java/com/betamuncher/app/data/repository/BetaRepository.kt) — `CACHE_MAX_AGE`, `UNKNOWN` recheck
- [core/.../util/PackageNameValidator.kt](../../core/src/main/java/com/betamuncher/app/util/PackageNameValidator.kt)
- [core/.../util/IconLoadDispatcher.kt](../../core/src/main/java/com/betamuncher/app/util/IconLoadDispatcher.kt)
