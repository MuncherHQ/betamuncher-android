# Docs changelog

Records structural changes to files under `docs/`. Product/version history for the app itself is
not tracked here.

## 2026-12-07 — Store prep from main

The release source is main; store assets were rebuilt there instead of recovered from the
unavailable local release branch.

### Added

- `docs/release/fdroid/com.betamuncher.app.yml` — draft fdroiddata recipe

### Updated

- `docs/release/play-console.md` — release source settled as main; assets now on main, including
  the six phone screenshots and their trademark caveat; capability-gated telemetry controls;
  account-access research findings; contact-address plan
- `docs/release/play-console.md` — sign-in kept on every build (option 2); web pages moved to the
  recommended contact addresses

## 2026-10-26 — Audit remediation sync

Brought the docs back in line with the audit-remediation branch (scan pipeline, background session
loss, Home and history, privacy safeguards, login). No ADRs added, deleted or superseded; accepted
ADRs whose facts drifted under an unchanged decision were amended in place.

### Updated

- `docs/adr/README.md` — documented in-place amendments (dated `Amended` banner) for drifted facts,
  keeping new ADRs for decision changes; pinning row now says CA root keys only
- `docs/adr/0002-play-html-scraping-with-user-session.md` — User-Agent derived at login and
  persisted; requests pinned to English; only a redirect to Google sign-in is a lost session
- `docs/adr/0004-encrypted-store-isolation-and-recovery.md` — session writes report whether they
  persisted; login completes only on a confirmed write
- `docs/adr/0006-beta-check-resilience-and-rate-limiting.md` — non-2xx/non-404 responses and
  non-sign-in redirects are not answers; 429 and `/sorry/` stop the batch; single pacing
  definition; background auth loss reminds instead of retrying
- `docs/adr/0007-single-transaction-sync-with-fresh-reads.md` — one transaction per scan chunk;
  chunked `removeUninstalled`
- `docs/adr/0008-enrollment-serialization-and-rate-limits.md` — only sign-in yields `NoCookies`;
  "Enroll all" shown only with in-app enrollment on
- `docs/adr/0009-room-plus-datastore-persistence-split.md` — bookkeeping flags, `PreferenceDefaults`,
  the `LOADING` consent state, the two SharedPreferences values outside both stores; corrected the
  claim that enrollment history lives in Room
- `docs/adr/0011-webview-as-sole-login-surface.md` — when the WebView is wiped; in-memory session
  until the encrypted write is confirmed; `androidx.browser` gone from the version catalog
- `docs/adr/0013-login-lands-off-the-beta-surface.md` — `PLAY_VERIFY_URL` with `hl=en`; URLs and
  decoder now in `LoginPageProof.kt`

Outside `docs/`, the same change set updated `CLAUDE.md` (every affected section, the commands and
the test list), `SECURITY.md` (sign-in surface timing; root-key pinning procedure), `README.md`
(feature list, flavor wording, sign-in privacy note) and the `settings_enrollment_history_summary`
string.

### Kept unchanged

- ADR-0001, ADR-0003 (superseded; intentional history)
- ADR-0005, ADR-0010, ADR-0012, ADR-0014 (unaffected by the change set)

## 2026-07-30 — ADR index cleanup

Audit of `docs/` (ADR-only tree). No ADRs deleted or merged — superseded records stay as history
per ADR conventions.

### Updated

- `docs/adr/README.md` — added ADR-0014 to the index; documented `Amended by` status; noted the
  amend convention; linked funding-links decision from "Decisions documented elsewhere"
- `docs/adr/0012-retire-the-paywall.md` — status/banner pointing at ADR-0014 for the external
  funding-links clause
- `docs/adr/0008-enrollment-serialization-and-rate-limits.md` — banner that the "pro feature"
  consequence is historical after ADR-0012
- `docs/adr/0010-platform-baseline-and-release-shrinking.md` — banner that `free`/`pro` were
  renamed `fdroid`/`play`

### Kept unchanged

- ADR-0001, ADR-0003 (superseded; intentional history)
- ADR-0002, ADR-0004–0007, ADR-0009, ADR-0011, ADR-0013, ADR-0014 (current and accurate)

### Not merged

- Login ADRs 0003 → 0011 → 0013 and paywall ADRs 0012 / 0014 remain separate supersede/amend
  chains rather than combined guides
