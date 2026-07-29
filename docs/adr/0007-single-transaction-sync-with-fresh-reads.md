# ADR-0007: Sync writes in one transaction over re-read state

**Status:** Accepted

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

## Decision

Perform all sync writes inside a single Room `withTransaction`, and **re-read the existing rows
from inside that transaction** rather than trusting the pre-check snapshot.

```
snapshot read (outside)   → decide which packages need checking   [cheap, staleness harmless]
network checks            → results map                            [slow, unlocked]
withTransaction {
    fresh read            → recompute diffs and merge flags        [authoritative]
    upsert statuses + insert version rows
}
```

Supporting decisions in the same path:

- A `syncMutex` serializes whole sync runs so a manual refresh and the periodic worker cannot
  interleave.
- `removeUninstalled` is skipped when the installed-package list is empty. An empty list means
  `PackageManager` returned nothing — a transient query failure would otherwise delete every row.
- Existing statuses are pre-fetched into a map keyed by package name rather than queried per app,
  eliminating an N+1 in the hot path.
- `versionCode` changes insert into `beta_versions` in the same transaction, so version history
  cannot record a version whose status row was never committed.

## Consequences

- Notification flags and hide-list state cannot be clobbered by a long-running scan.
- Counters (`newOpenCount`, `slotOpenedCount`) are computed against committed state, so
  notifications reflect real transitions.
- The database is read twice per sync. That cost is trivial next to the network phase.
- The transaction body must stay free of network and other suspending work. Moving a check inside
  it would hold a write transaction open for minutes and stall every reader.

## Enforced by

- [core/.../data/repository/BetaRepository.kt](../../core/src/main/java/com/betamuncher/app/data/repository/BetaRepository.kt) — `doSyncAll`, `db.withTransaction`
- [core/.../worker/BetaSyncWorker.kt](../../core/src/main/java/com/betamuncher/app/worker/BetaSyncWorker.kt) — notification dispatch after `syncAll`
- `core/src/test/.../BetaDaoTest.kt`
