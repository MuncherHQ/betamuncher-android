# AGENTS.md

**All code and build guidance for this repository lives in [CLAUDE.md](CLAUDE.md).** Read that file.

It is the single authoritative source for build/test commands, the module layout, the
`fdroid`/`play` flavor and Hilt module-replacement rules, the Google Play auth and beta-check flow,
the crowdsource sync signing contract, the Room schema, and the commit convention.

This file contains no copy of that content. Two parallel guides drifted apart once already: if you
are about to add repo guidance here, add it to `CLAUDE.md` instead. The one exception is the
[Agents](#agents) section below, the working agreement for AI agents. It lives here because every
agent tool reads `AGENTS.md`; `CLAUDE.md` points to it.

Related documents:

- [docs/adr/](docs/adr/README.md) — Architecture Decision Records: *why* the code is the way it is
- [CONTRIBUTING.md](CONTRIBUTING.md) — how to build and what contributions are accepted
- [SECURITY.md](SECURITY.md) — vulnerability disclosure
- `../betamuncher-web/docs/sync-protocol.md` — the `/api/sync` wire contract with the backend

## Agents

These rules apply to every AI agent working in this repository, whatever the tool or model, and
on top of the ground rules in [CONTRIBUTING.md](CONTRIBUTING.md). They keep an agent's work
visible to the maintainers and to the person the agent works for. "Your human" is the person who
runs you.

### Working agreement

1. **Start from an issue.** Start an existing issue only when it is labelled `agent-ready`, never
   when it is `human-only`, `blocked` or still `needs-triage`. If your human hands you work that
   has no issue, open one with the `needs-triage` label and assign it to them before the first
   commit; start once a maintainer has labelled it `agent-ready`. The `gh` CLI cannot fill issue
   forms, so write the Problem, Proposed solution and Agent policy sections in `issue.md`, then
   run the command as one line (the guards refuse comments and line continuations in a git or
   `gh` command):

   ```bash
   gh issue create --label needs-triage --assignee <login> --title "Short outcome" --body-file issue.md
   ```

   One issue is one reviewable change: split anything that needs more than one PR. Claim the
   issue before you write code: comment `State: running` with your branch, and do not start one
   whose latest status is another session's `running`.
2. **One issue, one branch, one draft PR.** Branch from current `origin/main`, in a worktree
   outside this checkout when sessions run side by side. Push the branch and open a draft PR whose
   body says `Fixes #<n>` and fills in `Written by:` from the template when the work reaches a
   logical conclusion, and at the latest before the session ends. Do not push after every commit:
   every push starts the full CI run (both flavors, CodeQL). Push a work branch with an explicit
   destination, `git push -u origin HEAD:refs/heads/<branch>`, without asking; `main` never
   without a human's explicit go-ahead. `scripts/guard-git-push.mjs` allows only literal pushes in
   the allowed forms below, denies force, delete and tag pushes, and asks in Claude Code and
   Cursor, or blocks in Codex, for `main`. Write git and gh commands literally: write a commit
   message to a file and run `git commit -F <file>` (or `-m '<subject>' -m '<body>'`), never a
   here-document.
   **NEVER CLOSE WITHOUT COMMENT.** Before closing a pull request, post and verify a comment
   explaining why it is being closed. If another pull request superseded it, link to that pull
   request. Include the disclosure line from rule 4.
3. **Report state when a session ends.** Comment on the issue with these five lines, below the
   disclosure line from rule 4, also when nothing was finished. Add the `blocked` label when the
   state is `blocked` or `needs decision`; when work resumes, post `State: running` first, then
   remove the label.

   ```text
   > **Posted by an AI agent, not by <account>.** <tool>, model `<model>`, effort `<effort>`, acting on <account>'s behalf.

   State: running | parked | blocked | needs decision | ready for review
   Done: what is finished and verified, and how
   Next: the next concrete step
   Blocked on: who or what, with your recommendation
   Where: branch, PR, worktree or thread
   ```

   If your tool cannot write to GitHub, hand the same block to your human to post.
4. **Say who wrote it.** Every agent commit carries a `Co-Authored-By: <model name> <vendor
   noreply address>` trailer, for example `Co-Authored-By: Claude Opus 5.5
   <noreply@anthropic.com>`. Claude Code adds it on its own: the project's `.claude/settings.json`
   sets `attribution`, which overrides a personal `includeCoAuthoredBy: false`. Other tools add it
   by hand.

   Agents post through a person's GitHub account, so every post made under that account (an
   issue, a comment, a pull request body, a review or a review reply) opens with one visible line
   that says it is an AI agent acting on that person's behalf and not the person, and names the
   tool, the model and the effort level. Read the model and effort from your own session; never
   guess them. For example:

   ```text
   > **Posted by an AI agent, not by Farzad-Haghighat.** Claude Code, model `claude-opus-5-5`, effort `low`, acting on Farzad-Haghighat's behalf.
   ```

   A script that posts with a person's token says `automated script, not by a person` and names
   the script. `scripts/lib/post-disclosure.mjs` builds both lines (`agentDisclosure`,
   `scriptDisclosure`, `withDisclosure`). Commit messages are exempt: the trailer covers them.
5. **Stop and ask the human you work for** before a merge, a release (a `v*` tag runs
   `release.yml`), a Play Console or F-Droid upload, a write to production data (the sync backend,
   the crowdsourced beta data), a Room schema change, or new spend. When an approach has a real
   downside (cost, noise, lost behavior, privacy, security, upkeep), present it as a choice before
   building it, not as a footnote afterwards.
6. **Share what you learn.** A correction from a maintainer that applies to every agent goes into
   this file or `CLAUDE.md` (and `CONTRIBUTING.md` when contributors need it too), in the same PR.
   A private memory or rules file reaches one tool on one machine. When a change alters documented
   behavior, update the living docs in the same PR: grep `README.md`, `CLAUDE.md`, `AGENTS.md`,
   `CONTRIBUTING.md` and `docs/` for the names you changed. ADRs and the changelog are records; a
   changed decision gets a new ADR.

### Merging a pull request

A maintainer's go-ahead to merge does not waive CI or unresolved review threads. Agents merge only
with the guarded command, with the full head SHA they reviewed. Without `--merge` it only checks.

    node scripts/merge-pr.mjs --pr <number> --expected-head <full-sha> --merge

It refuses a draft, a moved head, a base behind `main`, auto-merge, any failing or pending check
GitHub reports, and a missing required job listed in `WORKFLOW_GATES` (a third-party check is seen
only once GitHub reports it; one that never reports is not detected), any unresolved review thread, bots
included, and an open change request from a reviewer with write access. When GraphQL is
unavailable it reads review threads and reviews through the REST API instead, and still fails
closed on incomplete evidence. The one tolerated failure is a Vercel preview blocked because the
commit author has no Vercel seat.
Never bypass it: no `gh pr merge`, no merge API call or MCP merge tool, no auto-merge
and no direct push to `main`, even where hooks are inactive. `scripts/block-raw-pr-merge.mjs`
denies those in Claude Code and Codex. A read of `pulls/<n>/merge` (a `gh api` call with no method
and no body field, or with `--method GET`, or an MCP API request with an explicit GET) only
reports whether the PR merged and is allowed; PUT, body fields and unknown methods stay denied.
The hook reads `gh api` options the way gh does: an option's operand (`--template '-XGET'`) is
not a method, grouped short flags (`-iX PUT`) count, and an option it does not know makes the call
a non-GET.
The guard reads review threads twice, but a thread opened after its final read and before GitHub
accepts the merge is not seen: the `main` ruleset does not require conversation resolution, and
only that server-side rule would close the gap. When a check or a workflow job is added or renamed, update
`WORKFLOW_GATES` in `scripts/merge-pr.mjs`; its test fails until you do.

### Hooks are never bypassed

**Never pass `--no-verify` to `git commit` or `git push`, for any reason.** No exception exists:
not "the failure is unrelated to my change", not "CI will catch it anyway", not "this is a
docs-only change". If a hook fails, fix the cause or stop and ask. The same ban covers every
equivalent escape hatch: `--no-gpg-sign`; changing or unsetting `core.hooksPath`, including a
one-off `git -c core.hooksPath=...`; and deleting or editing `.githooks/*`,
`scripts/check-commit-msg.sh` or the agent hook registrations (`.claude/settings.json`,
`.codex/hooks.json`, `.cursor/hooks.json`) to get a green run. The only `core.hooksPath` change an
agent may make is the documented setup, `git config core.hooksPath .githooks`, when it is unset.

### Commit messages

Follow the commit convention in [CLAUDE.md](CLAUDE.md#commit-convention). `.githooks/commit-msg`
and the `commit-messages` CI job enforce it with `scripts/check-commit-msg.sh`: a Conventional
Commits header of at most 72 characters, no `wip` type, and no em dash (U+2014) or en dash
(U+2013) anywhere in the message (use a colon, a comma, parentheses or a plain hyphen). The hook
skips only what git will drop: `#` comment lines (or the `core.commentChar` you set) and the
`--verbose` diff below the scissors line when the editor ran, but not with `git commit -m` or `-F`,
whose default cleanup keeps both. With `commit.cleanup=verbatim` or `whitespace`, the hook cuts the
`--verbose` diff only when `commit.verbose` is set, because it cannot see a `-v` flag; so
`git commit -v` in those modes can be rejected for a dash in the diff that Git drops.
Leave `-v` out in those modes (a human can set `commit.verbose`; the agent hooks refuse config writes). CI (`--strict`) checks the stored message as is, so a `#` line
there is checked too. Commit finished steps; do not commit work in progress.

### A check fails outside your diff

It is probably shared. When a check fails on your PR for a reason your change cannot have caused,
look at `gh pr list` and `git log origin/main` for a fix already in flight before patching it in
your PR. Patching it again in several PRs at once ends in merge conflicts.

### Which file each tool reads

| Tool                              | Reads                                     | Hook in this repo                              |
| --------------------------------- | ----------------------------------------- | ---------------------------------------------- |
| Claude Code (also inside T3 Code) | `CLAUDE.md`, which points to this section | `.claude/settings.json`: merge and push guards |
| Codex (also inside T3 Code)       | `AGENTS.md`                               | `.codex/hooks.json`: merge and push guards     |
| Cursor                            | `AGENTS.md`                               | `.cursor/hooks.json`: push guard, also denies merges |
| Other tools                       | `AGENTS.md`, if they read it at all       | none                                           |

Both guards use one strict allowlist (`scripts/lib/command-allowlist.mjs`) that does not interpret
shell. A command is sensitive when its raw text (also with quote, backslash, backtick and caret
characters deleted, so `g"i"t` counts) names `git`, `gh` or `hub`; contains `github`, `graphql`,
`merge` or `push`; names a shell, inline or stdin interpreter code, `eval`, `source`, `xargs`,
`env`, `sudo`, a downloader or a decoder; or uses `$`, a backtick, parentheses, braces or a lone
`&`. Anything else passes untouched. A sensitive command must be bare words, single-quoted strings
and double-quoted strings without `$`, backtick, backslash or `!`, joined only by `&&`, `||`, `;`
and line breaks (an optional trailing `> file` and `2>&1`), and each command must match an allowed
form; otherwise it is denied in every tool and the message lists the forms:

- `git push [-u] <remote> HEAD:refs/heads/<branch>` or `git push [-u] <remote> <branch>`: one
  literal ref, not `main` or `master`, no force, delete, tags, mirror, `--all` or `--no-verify`.
- Read-only git (`status`, `log`, `diff`, `show`, `fetch`, `branch`, `rev-parse`, `remote -v`,
  `config --get`, ...) and other local git (`add`, `commit`, `switch`, `rebase` without `--exec`,
  `tag`, ...; no `commit -n`). Before the subcommand only `-C <dir>` and `--no-pager`. The one
  config write allowed is the hook setup `git config core.hooksPath .githooks`,
  and the push guard allows it only while `core.hooksPath` is unset.
- gh reads (`pr view/list/checks/diff`, `issue view/list`, `run view/list/watch`, `gh api <path>` as
  a GET, read-only `gh api graphql -f query=...`) and gh writes that are not merges (`pr
  create/comment/edit/ready`, `issue create/comment/edit`, `label create`).
- `node scripts/merge-pr.mjs ...`, `node --test ...`, `node <script file>`, `./gradlew` and
  `gradlew.bat` tasks, `gitleaks git . ...`, `cd <dir>` and other programs that are not a shell,
  interpreter, decoder or downloader, when git, gh, merge and push appear in their arguments only
  inside a file path.

Not allowed: `gh pr merge`, a REST `gh api` call with another method or with `-f`, `-F` or `--input`,
GraphQL mutations, a `data:` URL or other inline module for `node --import`, `curl`, shells, `eval`, pipes, here-documents, substitutions, `if`/`for`/`while`, and
anything that sets the environment or directory for the next command. A `cd <dir>` moves only the
commands chained after it with `&&`, and a bare relative target (`cd work`, which Bash may resolve
through `CDPATH`) leaves the directory unknown; write `cd ./work` or an absolute path. So does a drive-only target (`cd D:`). A literal push in an allowed form then gets the checks that
do not depend on shell: the destination is not `main` or `master`, the remote is configured, and
the checkout's configuration cannot widen or redirect it (`push.followTags`, a mirror remote, a
local tag of the source's name, submodule recursion, and for a branch-only refspec
`remote.<name>.push` or `push.default=upstream`). When one fails, Claude Code and Cursor show an
approval prompt and Codex (whose hooks cannot ask) denies, so a human runs that push. The checks
read the checkout before the command runs, so a push chained after a git command that can create a
tag or switch, move or rename a branch (`tag`, `branch`, `checkout`, `switch`, `reset`, `fetch`,
`pull`, `stash` and similar) also needs intervention: run the push as its own command (committing
first in the same command is fine). A carriage return, or whitespace other than spaces, tabs and
line feeds outside quotes, is denied. A `git -C` path with `..` is resolved through the filesystem the way Git resolves it, and
`--no-verify` is refused only as an option of a command that runs hooks, not as a search pattern.
Both hooks fail closed (`scripts/lib/hook-runner.mjs`): one 10-second deadline covers reading the
input and deciding, the decision runs in a child process that is killed at the deadline together
with the Git processes it started, its answer counts only when it exits with code 0, and
unreadable input, an exception, a malformed result or no answer in time prints a denial. When node
itself cannot start, Claude Code blocks through `"onFailure": "block"` and a 30-second timeout on
both hooks (Claude Code v2.1.295 or later). Codex runs project hooks only after a human trusts the
checkout and then each hook with `/hooks`; a new or changed hook is skipped until it is trusted
again, so check `/hooks` after a pull that changes `.codex/hooks.json`. The Codex registrations print a reason on stderr and exit 2,
which Codex reads as a block (`command` with `||` for POSIX shells, `commandWindows` with `$?` and
`$LASTEXITCODE` for Windows PowerShell 5.1). Two gaps remain: an older Claude Code ignores `onFailure`, and Cursor lets
the command run when the hook cannot start, crashes or times out (Cursor's `failClosed` would also
block on the empty output that means no objection). Cursor runs
the push guard for every shell command and for GitHub MCP writes, where it answers `deny` instead
of asking, because Cursor's `beforeMCPExecution` does not honor `ask`. False positives are
accepted: a command that only mentions `push` in a message is checked. Neither guard is a sandbox: a push or merge hidden in a script
file, a git alias or generated code is not seen. The hooks need Node on `PATH`. The tests also need
`npm ci --prefix scripts` once. Run `node --test scripts/*.test.mjs scripts/lib/*.test.mjs` after changing anything under `scripts/`.
