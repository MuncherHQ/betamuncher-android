# AGENTS.md

**All code and build guidance for this repository lives in [CLAUDE.md](CLAUDE.md).** Read that file.

Keep build commands and commit conventions in `CLAUDE.md`. Put detailed design and implementation
notes in [the architecture reference](docs/architecture.md). Read the [agent rules](#agents)
before starting work.

Related documents:

- [docs/architecture.md](docs/architecture.md) — full architecture, module layout, auth/beta-check flow, DB schema, key files, and tests (read on demand)
- [docs/adr/](docs/adr/README.md) — Architecture Decision Records: *why* the code is the way it is
- [CONTRIBUTING.md](CONTRIBUTING.md) — how to build and what contributions are accepted
- [SECURITY.md](SECURITY.md) — vulnerability disclosure

## Agents

Before starting work, read and follow the [working agreement for agents](docs/agent/working-agreement.md).
It covers issue eligibility, branch and draft PR workflow, disclosure, status reports, approval
requirements, commit hooks and the guarded merge command. Never bypass hooks or merge without
explicit maintainer approval.
