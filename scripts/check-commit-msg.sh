#!/bin/sh
# Checks one commit message against the repo's commit convention (CLAUDE.md,
# "Commit Convention"; CONTRIBUTING.md, "Commit messages").
#
# Usage:
#   sh scripts/check-commit-msg.sh <message-file>            # commit-msg hook
#   sh scripts/check-commit-msg.sh --strict <message-file>   # CI, per PR commit
#
# Rules:
#   - Conventional Commits header: <type>(<optional scope>)<optional !>: <subject>
#   - type is one of the types below. There is no `wip` type: commit finished
#     steps, or keep work in progress uncommitted.
#   - header at most 72 characters, subject starts lowercase, no trailing period
#   - a blank line between the header and the body
#   - no em dash (U+2014) or en dash (U+2013) anywhere in the message. Use a
#     colon, a comma, parentheses or a plain hyphen.
#
# Lines starting with `#` and everything below git's scissors line are ignored,
# as git strips them. A merge, cherry-pick or revert in progress is skipped:
# that message is someone else's text. Git's own `Revert "..."` headers pass.
# `fixup!` and `squash!` commits pass locally so `git rebase --autosquash`
# works; --strict (CI) rejects them, so they are squashed before merge.
#
# Plain POSIX sh plus grep, sed and awk, so it runs from Git for Windows, macOS
# and Linux without Node. scripts/check-commit-msg.test.mjs covers it.

set -u

TYPES='feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert'
MAX_HEADER=72

strict=0
if [ "${1:-}" = "--strict" ]; then
  strict=1
  shift
fi
if [ $# -ne 1 ] || [ ! -f "$1" ]; then
  echo "Usage: sh scripts/check-commit-msg.sh [--strict] <commit-message-file>" >&2
  exit 2
fi
file=$1

# Skip while git is replaying someone else's commit. Outside a repository
# (or in CI, which passes --strict) there is nothing to skip.
if [ "$strict" -eq 0 ]; then
  git_dir=$(git rev-parse --git-dir 2>/dev/null) || git_dir=
  if [ -n "$git_dir" ]; then
    for marker in MERGE_HEAD CHERRY_PICK_HEAD REVERT_HEAD; do
      if [ -f "$git_dir/$marker" ]; then
        echo "$marker present; skipping the commit message check."
        exit 0
      fi
    done
  fi
fi

# The message as git will store it: drop a UTF-8 BOM and carriage returns,
# stop at the scissors line, drop comment lines.
bom=$(printf '\357\273\277')
message=$(tr -d '\r' <"$file" | sed "1s/^$bom//" |
  awk '/^# -+ >8 -+$/ { exit } /^#/ { next } { print }')
# Leading blank lines are not part of the header.
message=$(printf '%s\n' "$message" | awk 'NF { started = 1 } started { print }')

errors=0
fail() {
  echo "commit message: $1" >&2
  errors=$((errors + 1))
}

header=$(printf '%s\n' "$message" | sed -n '1p')
second=$(printf '%s\n' "$message" | sed -n '2p')

if [ -z "$header" ]; then
  fail "the message is empty"
else
  case "$header" in
    'fixup! '* | 'squash! '* | 'amend! '*)
      if [ "$strict" -eq 1 ]; then
        fail "'$header' must be squashed into its target before merge (git rebase -i --autosquash)"
      fi
      ;;
    'Revert "'*)
      # Git's generated revert header quotes the reverted header, so it can
      # run past 72 characters; it is still a revert.
      ;;
    *)
      if ! printf '%s\n' "$header" |
        grep -Eq "^($TYPES)(\([a-z0-9][a-z0-9._/-]*\))?!?: [^ ]"; then
        fail "header must be '<type>(<optional scope>): <subject>' with type one of: $(echo "$TYPES" | sed 's/|/, /g')"
        case "$header" in
          wip* | WIP*) fail "there is no wip type: commit a finished step instead" ;;
        esac
      else
        subject=${header#*: }
        case "$subject" in
          [A-Z]*) fail "subject must start lowercase: '$subject'" ;;
        esac
        case "$subject" in
          *.) fail "subject must not end with a period" ;;
        esac
      fi
      length=$(printf '%s' "$header" | awk '{ print length($0) }')
      if [ "$length" -gt "$MAX_HEADER" ]; then
        fail "header is $length characters; the limit is $MAX_HEADER"
      fi
      ;;
  esac
fi

if [ -n "$second" ]; then
  fail "leave a blank line between the header and the body"
fi

# U+2014 is the bytes E2 80 94 and U+2013 is E2 80 93. LC_ALL=C makes grep
# match bytes whatever the user's locale is.
em=$(printf '\342\200\224')
en=$(printf '\342\200\223')
dash_lines=$(printf '%s\n' "$message" | LC_ALL=C grep -n -e "$em" -e "$en")
if [ -n "$dash_lines" ]; then
  fail "em/en dashes (U+2014/U+2013) found. Replace each with a colon, comma, parentheses or a plain hyphen (-):"
  printf '%s\n' "$dash_lines" | sed 's/^/  line /' >&2
fi

if [ "$errors" -gt 0 ]; then
  echo "See CONTRIBUTING.md, \"Commit messages\". Example: fix: treat ineligible play pages as full not open" >&2
  exit 1
fi
exit 0
