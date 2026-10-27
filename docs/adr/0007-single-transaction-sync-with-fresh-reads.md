# ADR-0007: Sync writes in one transaction over re-read state

**Status:** Accepted

> **Amended 2026-10-26:** An installed-app scan now writes one transaction per chunk of
> `SCAN_CHUNK_SIZE` (25) packages instead of one for the whole scan, so a scan stopped part-way
> keeps what it finished; the "one transaction" of the title is now one per chunk. Each chunk
> follows every rule below. `removeUninstalled` deletes in chunks too. The decision — write inside a
> transaction over freshly re-read rows — is unchanged.

## Context

A sync run reads existing statuses, spends minutes on network checks
([ADR-0006](0006-beta-check-resilience-and-rate-limiting.md)), then writes results back. Several
per-row fields are *not* derived from the network response and must survive that write:

- `notifiedAt` — whether the user was already told about this open beta
- `previousStatus` / `slotOpenedNotifiedAt` — slot-opening detection state
- `isHidden` — the user's hide-list choice

The pre-check snapshot is stale by the time writes happen. During those minutes the notification
path may have stamped `notifiedAt`, or the user may have hidden an app. Writing rows built from the
snapshot silently reverts those changes — and a reverted `notifiedAt` means the user is notified
about the same beta again on every sync.

Status-change detection has the same hazard: `newOpenCount` and `slotOpenedCount` compare current
against previous status, so comparing against a stale previous value produces phantom notifications.

A long scan has a second hazard: WorkManager stops a worker after 10 minutes. At one to two seconds
per paced request, a few hundred apps outlast that. With a single write after the last request, the
worker was stopped with nothing saved, and every later run started from the same stale cache and
was stopped at the same point — on a large device the background scan could never finish.

## Decision

Perform sync writes inside Room `withTransaction` — one per chunk of `SCAN_CHUNK_SIZE` (25)
packages for an installed-app scan, one in total for a wishlist sync — and **re-read the existing
rows from inside each transaction** rather than trusting the pre-check snapshot.

```
snapshot read (outside)       → decide which packages need checking   [cheap, staleness harmless]
for each chunk of 25 {
    network checks            → chunk results                          [slow, unlocked]
    withTransaction {
        fresh read            → recompute diffs and merge flags        [authoritative]
        skip rows whose checkedAt moved since the snapshot
        upsert statuses (stamped with the chunk's time) + insert version rows
    }
}
```

Supporting decisions in the same path:

- A `syncMutex` serializes whole sync runs so a manual refresh and the periodic worker cannot
  interleave.
- `BetaChecker.checkBatchDetailed` hands results to an `onChunk` callback every chunk and once more
  at the end, from the same paced loop, and `BetaRepository.persistInstalledResults` writes each
  chunk. A chunk stamps `checkedAt` and `detectedAt` with its own time, not the scan's start, so the
  next run resumes exactly where a stopped one ended; the chunks' opening counts are summed.
- A row whose `checkedAt` moved since the snapshot was written by a verified enrollment while its
  request was in flight. Every chunk skips it, so an older Play answer cannot undo the enrollment,
  including one that lands between chunks.
- `removeUninstalled` is skipped when the installed-package list is empty, by the repository and
  now by the DAO itself. An empty list means `PackageManager` returned nothing — a transient query
  failure would otherwise delete every row. The DAO takes the difference in Kotlin and
  deletes in `IN` chunks of 500 inside one `@Transaction`: API 26–30 ship SQLite with a 999-variable
  limit, and the old `NOT IN (:list)` bound one variable per installed package, so a device with
  more than 999 apps failed every scan before checking anything.
- Existing statuses are pre-fetched into a map keyed by package name rather than queried per app,
  eliminating an N+1 in the hot path.
- `versionCode` changes insert into `beta_versions` in the same transaction, so version history
  cannot record a version whose status row was never committed.

## Consequences

- Notification flags and hide-list state cannot be clobbered by a long-running scan.
- Counters (`newOpenCount`, `slotOpenedCount`) are computed against committed state, so
  notifications reflect real transitions.
- A scan stopped by cancellation, a rate limit, an expired session or WorkManager's 10-minute
  limit keeps every chunk already written, and loses at most one chunk (about half a minute of
  requests).
- A scan is no longer atomic as a whole: readers see its results arrive chunk by chunk (Home's list
  updates mid-scan). Each chunk is atomic, and alerts come from pending rows rather than from a
  finished scan's totals.
- The database is read once per chunk plus the snapshot. That cost is trivial next to the network
  phase.
- The transaction body must stay free of network and other suspending work. Moving a check inside
  it would hold a write transaction open for minutes and stall every reader. `onChunk` runs between
  requests, so it must stay database work only.

## Enforced by

- [core/.../data/repository/BetaRepository.kt](../../core/src/main/java/com/betamuncher/app/data/repository/BetaRepository.kt) — `doSyncAll`, `persistInstalledResults`, `SCAN_CHUNK_SIZE`, `db.withTransaction`
- [core/.../data/remote/BetaChecker.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BetaChecker.kt) — `checkBatchDetailed`'s `onChunk`
- [core/.../data/local/dao/BetaDao.kt](../../core/src/main/java/com/betamuncher/app/data/local/dao/BetaDao.kt) — chunked `removeUninstalled`
- [core/.../worker/BetaSyncWorker.kt](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt) — notification dispatch after `syncAll`
- `core/src/test/.../BetaDaoTest.kt`, `BetaRepositoryTest.kt`, `BetaCheckerTest.kt`
