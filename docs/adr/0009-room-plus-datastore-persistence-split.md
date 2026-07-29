# ADR-0009: Room for entities, Preferences DataStore for settings

**Status:** Accepted

## Context

The app persists two kinds of state with different shapes and different consequences for loss:

- **Scan results** — one row per package with status history, notification bookkeeping, hide flags,
  and a foreign-keyed version history. Queried with filters, sorts, and joins; observed reactively
  by the UI; written transactionally by sync ([ADR-0007](0007-single-transaction-sync-with-fresh-reads.md)).
- **User settings** — a couple of dozen scalars: notification toggle, scan interval, sort/view mode,
  and the privacy consent flags that gate telemetry and crowdsourcing.

Losing scan results is an inconvenience — the next sync rebuilds them. Losing or misreading a
consent flag is a privacy incident: a default-read of "enabled" would upload data the user never
opted into.

## Decision

Use **Room** for entities and **Preferences DataStore** for settings, with no overlap.

Room:
- Three tables — `beta_status`, `wishlist`, `beta_versions` (FK `CASCADE` to `beta_status`).
- Schema export on (`exportSchema = true`, `core/schemas/`), currently version 3.
- **Explicit `Migration` objects only.** `MIGRATION_1_2` and `MIGRATION_2_3` are additive `ALTER
  TABLE` / `CREATE TABLE IF NOT EXISTS`. `fallbackToDestructiveMigration()` is deliberately *not*
  configured: a missing migration must fail the build's test suite loudly rather than wipe user
  data — including the hide list and enrollment history — on upgrade.

DataStore:
- A single `settingsDataStore` with keys centralized in `PreferencesKeys`.
- Consent keys (`PRIVACY_CONSENT_COMPLETED`, `CROWDSOURCE_ENABLED`, `CRASH_REPORTING_ENABLED`,
  `ANALYTICS_ENABLED`) **default to `false`/off at every read site**. The default is opt-out, so a
  fresh install, a failed read, or a key added in a later version can never mean "enabled".
- `BetaSyncWorker` reads consent from DataStore immediately before upload rather than caching it,
  so a toggle takes effect on the next sync.

Neither store holds secrets. Cookies, device id, and signing key live in encrypted storage
([ADR-0004](0004-encrypted-store-isolation-and-recovery.md)).

## Consequences

- Every schema change requires a hand-written migration plus a bump of `version`, and the exported
  schema must be committed. This is the intended friction.
- Settings get no schema validation — a typo in a `PreferencesKeys` name silently reads the default.
  For consent keys the default is off, so the failure mode is "feature appears disabled", not
  "data leaks".
- Two persistence APIs mean two observation idioms (`Flow` from Room queries, `Flow` from
  DataStore) that ViewModels must combine; `HomeViewModel` loads preferences *before* starting the
  Room observer to avoid emitting a first frame with default filters.
- No settings backup/restore is configured, so settings do not survive device migration.

## Enforced by

- [core/.../data/local/AppDatabase.kt](../../core/src/main/java/com/betamuncher/app/data/local/AppDatabase.kt) — migrations, `exportSchema`
- [core/.../di/AppModule.kt](../../core/src/main/java/com/betamuncher/app/di/AppModule.kt) — `addMigrations`, no destructive fallback
- [core/.../data/local/PreferencesManager.kt](../../core/src/main/java/com/betamuncher/app/data/local/PreferencesManager.kt)
- `core/schemas/`, `core/src/test/.../BetaDaoTest.kt`
