# Contributing to BetaMuncher

Thanks for your interest in BetaMuncher. Bug reports, beta-detection reports, ideas and pull
requests are all welcome. This guide covers how to report problems, how to get a change merged,
and how to build and test the app.

By participating you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Reporting problems

- **Bugs.** Open a [bug report](https://github.com/MuncherHQ/betamuncher-android/issues/new/choose)
  with steps to reproduce, what you expected, what happened, your Android version and device, and
  the build flavor (`fdroid` or `play`).
- **Wrong beta status.** If the app shows the wrong status for an app (says open when it is full,
  or unknown when Play clearly shows a beta), use the **Wrong beta status for an app** form. Google changes
  its pages without notice, and these reports are how the parser keeps up.
- **Questions and ideas.** Ask in [Discussions](https://github.com/MuncherHQ/betamuncher-android/discussions)
  first. A feature request issue works too; describe the problem before the solution.
- **Security vulnerabilities.** Do **not** open a public issue. Follow [SECURITY.md](SECURITY.md).

New issues start with the `needs-triage` label. A maintainer then labels each one `agent-ready`
(an AI agent may implement it), `human-only` (sign-in, secrets, store releases, product judgment
or a fragile area) or `blocked` (waits on a decision or on something outside the project). The
**Agent policy** field at the end of each form is for that maintainer; leave it blank when you file.

## Pull requests

### Before you start

- **Small fixes** (typos, an obvious bug, a test) can go straight to a pull request.
- **Anything larger**, or anything that changes behavior, sign-in, sync, storage or the build:
  open an issue or discussion first so we can agree on the approach before you spend time on it.
- Read the **[architecture decision records](docs/adr/README.md)** for the area you are touching.
  [CLAUDE.md](CLAUDE.md) is the detailed guide to how the code works today. It is written for AI
  coding agents but is just as useful to people.

### Ground rules

These come from accepted ADRs and are enforced in review:

- **No feature gating.** Never gate a feature on build flavor, payment or subscription. Flavors are
  distribution channels that differ only in which SDKs they link
  ([ADR-0012](docs/adr/0012-retire-the-paywall.md)).
- **The F-Droid flavor stays clean.** Nothing that links Sentry, PostHog, Play Billing or Google Play
  libraries (Play Integrity, Play services) may reach `core/` or the `fdroid` classpath.
  `./gradlew :app:verifyFdroidFlavorIsClean` checks this, including transitive dependencies.
- **Privacy by default.** New network calls must be documented and gated on the relevant consent
  flag. Analytics events never carry a package name or any other app identifier. The crowdsource
  upload reads only `BetaDao.getVisibleWithBetas()`.
- **Sign-in is sensitive.** Changes to the login flow, cookies or User-Agent need verification
  with a real sign-in on a real device; say so in the PR. Do not reintroduce a Custom Tab login
  ([ADR-0011](docs/adr/0011-webview-as-sole-login-surface.md)).
- **Changing a decision means a new ADR.** If your change reverses or amends an accepted ADR,
  include a new ADR in the same PR rather than editing the old decision.

### Workflow

1. Fork the repository and create a branch from `main` (for example `fix/wishlist-dedupe`).
2. Make your change, with tests. Bug fixes should come with a test that fails without the fix.
3. Keep documentation in step: update `README.md`, `CLAUDE.md` or an ADR when behavior they
   describe changes.
4. Run the checks below.
5. Open a pull request and fill in the template, including the `Written by:` line. Keep each PR
   to one logical change, and link the issue it resolves.

A maintainer never closes a pull request without a comment explaining why, and links the pull
request that replaced it if there is one.

CI must pass before a PR is merged. GitHub asks a maintainer to approve workflow runs for
first-time contributors, so your first CI run may wait a little.

### Commit messages

We use [Conventional Commits](https://www.conventionalcommits.org/):

```
<type>(<optional scope>): <subject>
```

- Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- Subject in lowercase, imperative, no trailing period, at most 72 characters
- Example: `fix: treat ineligible play pages as full not open`
- No `wip` type, and no em dash or en dash anywhere in the message: use a colon, a comma,
  parentheses or a plain hyphen

A local `commit-msg` hook can check this as you commit. It is optional, because CI runs the same check.

Before you install it, run `git config --show-origin core.hooksPath`:

- It prints nothing: install the hook as below, unless the clone already has its own `commit-msg` hook.
- It prints `.githooks`: remove that setting from the file it names, then install the hook.
- It prints any other folder: skip the hook. The copy would overwrite a hook your other projects use.

```bash
cp scripts/check-commit-msg.sh "$(git rev-parse --git-path hooks)/commit-msg"
chmod +x "$(git rev-parse --git-path hooks)/commit-msg"
```

Run it from `main`, in a POSIX shell (Git Bash on Windows), and again when the script changes. It is
a copy on purpose: do not point `core.hooksPath` at a folder in the repository, because Git would
then run the hooks of whichever branch you check out.

It is plain POSIX `sh` (Git for Windows ships one), so it needs no extra tools. The **Commit
Policy** check runs the same script, `scripts/check-commit-msg.sh`, on every commit of a pull
request, so a message the hook would reject also fails CI. Do not skip the hook with
`--no-verify`; fix the message instead (`git commit --amend`, or `git rebase -i` for older
commits).

### AI-assisted contributions

AI coding tools are welcome, and the repository includes [CLAUDE.md](CLAUDE.md) for them. You are
still the author: understand, test and be ready to explain every line you submit.

- Name the tool and model on the `Written by:` line of the pull request template.
- Commits an agent wrote carry a `Co-Authored-By:` trailer naming the model (Claude Code adds it
  on its own).
- An agent that posts issues, comments or pull requests for you follows the working agreement in
  [AGENTS.md](AGENTS.md#agents): each post opens with a line saying an AI agent wrote it on your
  behalf, and agent pull requests are opened as drafts.

## Building from source

### Requirements

- **JDK 21** (Temurin recommended). This is what CI uses to run Gradle. The modules compile to
  Java 17 bytecode on purpose; leave that alone.
- **Android SDK.** Android Studio is the easy path, but a command-line SDK install works too.
- Nothing else. **No API keys are required to build or run the app.** Sentry and PostHog exist
  only in `play` builds, are opt-in, and are skipped entirely when their keys are blank.

Use `./gradlew` on macOS and Linux and `.\gradlew.bat` on Windows. Gradle downloads its own
distribution, so do not install it separately.

### Build

Both flavors build from this repository alone, and every feature is in both
([ADR-0012](docs/adr/0012-retire-the-paywall.md)).

```bash
./gradlew assembleFdroidDebug         # F-Droid flavor: no Sentry, no PostHog, no Play Billing
./gradlew assemblePlayDebug           # Play flavor: adds opt-in telemetry and the in-app tip jar
```

The F-Droid debug APK lands in `app/build/outputs/apk/fdroid/debug/`. Debug builds include a demo
mode (tap the lock icon on the sign-in screen five times) that serves fabricated data, so you can
exercise the UI without a Google account.

### Checks to run before you push

These are the same checks CI runs, and all of them are blocking:

```bash
./gradlew assembleFdroidDebug assembleFdroidRelease assemblePlayDebug
./gradlew :app:verifyFdroidFlavorIsClean
./gradlew :core:testDebugUnitTest :app:testFdroidDebugUnitTest :app:testPlayDebugUnitTest
./gradlew coverage                    # coverage floors are ratchets: they fail if coverage drops
./gradlew staticAnalysis lint         # detekt + ktlint, then Android Lint
```

- **Static analysis** runs against baselines in `config/`. Fix new findings in the code; do not
  grow the baselines.
- **Formatting** follows `.editorconfig` and ktlint.
- **Room schema changes** need a version bump, a `MIGRATION_n_n+1` in `AppDatabase.kt`, the
  exported schema in `core/schemas/`, and a case in `AppDatabaseMigrationTest`.
- **New dependencies:** run `verifyFdroidFlavorIsClean`. It walks the resolved runtime graph, so a
  transitive pull of Sentry, PostHog, Play Billing or Google Play libraries fails as loudly as a
  direct one.

### local.properties

`local.properties` is gitignored. Copy `local.properties.example` and fill in only what you need.
Everything is optional for a debug build except `sdk.dir`, which Android Studio writes for you.

```properties
sdk.dir=/path/to/Android/Sdk

# Optional, play builds only. Blank means the SDKs are never initialized.
SENTRY_DSN=
POSTHOG_API_KEY=
```

Release signing and store publishing are maintainer tasks, described in
[docs/release/RELEASING.md](docs/release/RELEASING.md).

### Secret scanning

Every push and pull request is scanned with [gitleaks](https://github.com/gitleaks/gitleaks)
across the **whole git history**, not just the diff. A credential that was committed and deleted in
a later commit is still in the history and still compromised, so removing it from the working tree
does not clear the check.

To run the same scan locally, first over the committed history, then over the working tree
(including untracked files):

```bash
gitleaks git . --config .gitleaks.toml --redact
gitleaks dir . --config .gitleaks.toml --redact
```

If it flags something that genuinely cannot be a live credential (test vectors, sample data), add
an allowlist entry to [`.gitleaks.toml`](.gitleaks.toml) explaining *why it is not a secret*, not
that it is noisy. If it flags something real, **rotate the credential first**. Rewriting history is
cleanup, not remediation.

## License

BetaMuncher is licensed under the [GNU General Public License v3.0 or later](LICENSE). By
submitting a contribution you agree to license it under the same terms. No separate contributor
agreement is required.
