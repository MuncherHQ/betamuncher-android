# Docs changelog

Records structural changes to files under `docs/`. Product/version history for the app itself is
not tracked here.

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
