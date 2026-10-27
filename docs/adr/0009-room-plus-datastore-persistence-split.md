# ADR-0009: Room for entities, Preferences DataStore for settings

**Status:** Accepted

> **Amended 2026-10-26:** DataStore also holds two bookkeeping flags, not only user settings;
> shared defaults live once in `PreferenceDefaults`; the consent gate has an explicit "not read yet"
> state. The two values kept in plain SharedPreferences outside both stores (the enrollment history
> log, and the Play User-Agent new on this date) are now named, and the Room bullet no longer
> counts enrollment history as Room data. The decision is unchanged.

## Context

The app persists two kinds of state with different shapes and different consequences for loss:

- **Scan results** — one row per package with status history, notification bookkeeping, hide flags,
  and a foreign-keyed version history. Queried with filters, sorts, and joins; observed reactively
  by the UI; written transactionally by sync ([ADR-0007](0007-single-transaction-sync-with-fresh-reads.md)).
- **User settings** — a couple of dozen scalars: notification toggle, scan interval, sort/view mode,
  and the privacy consent flags that gate telemetry and crowdsourcing — plus a few bookkeeping
  flags the app itself sets.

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
  data — including the hide list and version history — on upgrade.

DataStore:
- A single `settingsDataStore` with keys centralized in `PreferencesKeys`, and the defaults several
  readers share (notifications on, 12-hour interval) held once in `PreferenceDefaults`, so Settings
  can never show one value while the scheduler or worker acts on another. Code in `core` takes the
  store from Hilt (`DataStore<Preferences>`, provided by `AppModule`), not from the
  `Context.settingsDataStore` delegate, whose per-process cache makes direct users untestable.
- Besides settings, the store holds two **bookkeeping flags** the app sets itself:
  `DEVICE_DATA_DELETION_PENDING` (a requested crowdsource deletion is not yet confirmed, so uploads
  stay blocked) and `SIGN_IN_REMINDER_POSTED` (the reminder for the current lost session has been
  shown). Both read as absent by default, which means "nothing outstanding".
- Consent keys (`PRIVACY_CONSENT_COMPLETED`, `CROWDSOURCE_ENABLED`, `CRASH_REPORTING_ENABLED`,
  `ANALYTICS_ENABLED`) **default to `false`/off at every read site**. The default is opt-out, so a
  fresh install, a failed read, or a key added in a later version can never mean "enabled".
- `BetaSyncWorker` reads consent from DataStore immediately before upload rather than caching it,
  so a toggle takes effect on the next sync.
- DataStore reads asynchronously, so the first-run consent gate distinguishes "not read yet"
  (`PrivacyConsentState.LOADING`, which draws nothing) from "not answered". Folding the first frames
  into "not answered" flashed the consent dialog at every cold start; folding them into "answered"
  would start the app before the user's privacy choice.

Neither store holds secrets. Cookies, device id, and signing key live in encrypted storage
([ADR-0004](0004-encrypted-store-isolation-and-recovery.md)). Two values live outside both stores,
each in its own plain SharedPreferences file: the enrollment history (`EnrollmentHistoryStore`, a
capped display-only JSON log with no queries, relations or schema to migrate), and the Play
User-Agent derived at login ([ADR-0002](0002-play-html-scraping-with-user-session.md)), owned by
`PlayHttpConstants` in `play_http`. The User-Agent is not a secret, and keeping it out of the
encrypted stores means a keystore failure cannot change how the app identifies itself to Play.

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
- [core/.../data/local/PreferencesManager.kt](../../core/src/main/java/com/betamuncher/app/data/local/PreferencesManager.kt) — `PreferencesKeys`, `PreferenceDefaults`
- [core/.../ui/component/PrivacyConsentViewModel.kt](../../core/src/main/java/com/betamuncher/app/ui/component/PrivacyConsentViewModel.kt) — the `LOADING` consent state
- `core/schemas/`, `core/src/test/.../BetaDaoTest.kt`, `PrivacyConsentViewModelTest.kt`
