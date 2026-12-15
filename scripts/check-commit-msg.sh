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
# The hook checks only what git will drop, nothing more: comment lines when git
# strips them, and the scissors line with everything below it when an editor
# ran (the `--verbose` diff). Git runs the hook with GIT_EDITOR=: when no
# editor opened (`-m`, `-F`, `--no-edit`); its default cleanup is then
# `whitespace`, which keeps a `#` line, so the hook checks that line too.
# --strict (CI) reads a message git already stored, so it drops nothing.
# A merge, cherry-pick or revert in progress is skipped:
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

# Which parts of the file git will drop. The default cleanup is `strip` when
# an editor ran and `whitespace` when none did; `--cleanup` on the command line
# is invisible to the hook, so `-m` with `--cleanup=strip` checks more than git
# stores, never less. core.commentChar and core.commentString are one setting
# (the last wins). With `auto` Git picks the first of `#;@!$%^&|:` that starts
# no line of the buffer before editing and writes its template comments with
# it. When the editor ran, the hook reads the character from Git's "Please
# enter the commit message" line; without one it scans commit.template if set
# (else Git's own template, which takes `#`), never the edited text. Without an
# editor the message is the buffer, so the hook scans the message.
# The scissors line only appears when an editor ran. Git cuts there with
# `--verbose` (in any mode) and in `scissors` mode; `strip` and the default
# drop the cut line as a comment, and with `git commit -v` (invisible to the
# hook) the diff below it, so the hook cuts in those modes too. `verbatim` and
# `whitespace` keep the cut line and the text below unless `commit.verbose` is
# set, so there the hook checks it.
strip_comments=0
cut_at_scissors=0
comment='#'
if [ "$strict" -eq 0 ]; then
  editor_used=1
  [ "${GIT_EDITOR-}" = ":" ] && editor_used=0
  cleanup=$(git config --get commit.cleanup 2>/dev/null | tr 'A-Z' 'a-z')
  case "${cleanup:-default}" in
    strip) strip_comments=1 ;;
    default) strip_comments=$editor_used ;;
  esac
  if [ "$editor_used" -eq 1 ]; then
    case "${cleanup:-default}" in
      verbatim | whitespace)
        verbose=$(git config --type=bool --get commit.verbose 2>/dev/null)
        [ "$verbose" = "true" ] && cut_at_scissors=1
        ;;
      *) cut_at_scissors=1 ;;
    esac
  fi
  configured=$(git config --get-regexp '^core\.comment(char|string)$' 2>/dev/null |
    sed -n '$s/^[^ ]* \{0,1\}//p')
  case "$configured" in
    '') ;;
    auto)
      candidates_scan='
        BEGIN { candidates = "#;@!$%^&|:" }
        { first[substr($0, 1, 1)] = 1 }
        help && found == "" && /^. Please enter the commit message/ &&
          index(candidates, substr($0, 1, 1)) { found = substr($0, 1, 1) }
        END {
          if (found != "") { print found; exit }
          if (help) { print ""; exit }
          for (i = 1; i <= length(candidates); i++) {
            c = substr(candidates, i, 1)
            if (!(c in first)) { print c; exit }
          }
          print "#"
        }'
      if [ "$editor_used" -eq 1 ]; then
        comment=$(tr -d '\r' <"$file" | LC_ALL=C awk -v help=1 "$candidates_scan")
        if [ -z "$comment" ]; then
          template=$(git config --path --get commit.template 2>/dev/null)
          if [ -n "$template" ] && [ -r "$template" ]; then
            comment=$(tr -d '\r' <"$template" | LC_ALL=C awk -v help=0 "$candidates_scan")
          else
            comment='#'
          fi
        fi
      else
        comment=$(tr -d '\r' <"$file" | LC_ALL=C awk -v help=0 "$candidates_scan")
      fi
      ;;
    *) comment=$configured ;;
  esac
fi

# The hook gets the message in i18n.commitEncoding (default UTF-8). CI
# (--strict) checks the stored UTF-8 message as is.
encoding=
if [ "$strict" -eq 0 ]; then
  encoding=$(git config --get i18n.commitEncoding 2>/dev/null)
  case $(printf '%s' "$encoding" | tr 'A-Z' 'a-z') in
    '' | utf-8 | utf8) encoding= ;;
  esac
fi
cannot_convert() {
  echo "Commit message: cannot convert it from i18n.commitEncoding $encoding to UTF-8." >&2
  exit 1
}
# Git writes the configured comment prefix as its literal bytes and the
# scissors text is ASCII, so the raw-byte filter below compares them as they
# are; only the kept message is converted.
scissors="$comment ------------------------ >8 ------------------------"

# The message as git will store it: drop carriage returns, then what the
# cleanup above removes. The cut and the strip work on the raw bytes, so text
# git discards (a diff below the scissors line, say) never reaches the
# conversion; only the kept text is converted to UTF-8, so the character count
# and every other check read characters. A UTF-8 BOM is dropped before the
# cut and again after the conversion.
bom=$(printf '\357\273\277')
kept=$(tr -d '\r' <"$file" | LC_ALL=C sed "1s/^$bom//" |
  LC_ALL=C awk -v strip="$strip_comments" -v cut="$cut_at_scissors" -v c="$comment" -v scissors="$scissors" '
    {
      line = $0
      sub(/[ \t]+$/, "", line)
      if (cut && line == scissors) exit
      if (strip && index($0, c) == 1) next
      print
    }')
message=$kept
if [ -n "$encoding" ]; then
  message=$(printf '%s\n' "$kept" | iconv -f "$encoding" -t UTF-8 2>/dev/null) ||
    cannot_convert
fi
message=$(printf '%s\n' "$message" | sed "1s/^$bom//")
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
      # Characters, not bytes, whatever the caller's locale: count every byte
      # except UTF-8 continuation bytes (0x80 to 0xBF).
      length=$(printf '%s' "$header" | LC_ALL=C tr -d '\200-\277' | wc -c)
      length=$((length))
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
