#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 28-release-documents (spec.md AC-1 to AC-8):
# CHANGELOG.md has a "## 2.0.0" heading; docs/SPEC.md is the main
# branch's file with at most three lines added at the top, one naming
# docs/SPEC-R2.md; every ${VAR} that compose.yaml reads is a VAR= line in
# .env.example inside a group that has a "#" comment line; docs/STATUS.md
# names every backlog run with the backlog's status word; the walkthrough
# index maps every done run 02 to 27 to an existing walkthrough file;
# KNOWN_LIMITATIONS lists no built feature (profiles, tier schedules) as
# deferred but keeps email, password reset, Stripe and HTTPS with their
# SRS numbers; ADR-004 is superseded by ADR-005, ADR-005 to 008 exist,
# TD-01 is closed and TECH_DEBT names CSRF on administrator forms, the
# in-memory rate limiter and the code-level append-only audit log; the
# README names the scripts, tools, administrator, fallback tag and every
# variable of .env.example.
# AC-9 (fresh clone) and AC-10 (scripts/verify.sh) are run by hand.
#
#   work/active/28-release-documents/acceptance.sh
#
# Needs bash, git (with a local "main" branch), grep, awk and python3
# (standard library only). No stack and no network. Never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

BACKLOG="work/backlog.md"
STATUS="docs/STATUS.md"
CHANGELOG="CHANGELOG.md"
SPEC="docs/SPEC.md"
COMPOSE="compose.yaml"
ENV_EXAMPLE=".env.example"
WALK_DIR="docs/walkthroughs"
WALK_INDEX="$WALK_DIR/README.md"
LIMITS="docs/KNOWN_LIMITATIONS.md"
TECH_DEBT="docs/TECH_DEBT.md"
ADR_DIR="docs/adr"
README="README.md"
# The most lines docs/SPEC.md may gain at the top (spec: "one line"; room for a blank line).
MAX_SPEC_LINES_ADDED=3

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Prints "number slug status" for each run row of the backlog table
# (| NN | slug | goal | spec | depends | status |).
backlog_runs() {
  awk -F'|' '/^\|[[:space:]]*[0-9][0-9][[:space:]]*\|/ {
    n = $2; s = $3; st = $(NF - 1)
    gsub(/[[:space:]`]/, "", n); gsub(/[[:space:]`]/, "", s); gsub(/[[:space:]]/, "", st)
    print n, s, st
  }' "$BACKLOG"
}

# --- AC-1: CHANGELOG has a 2.0.0 heading --------------------------------------------------
check_changelog() {
  if [ ! -f "$CHANGELOG" ]; then
    fail "AC-1: $CHANGELOG exists"
    return
  fi
  if grep -Eq '^##[[:space:]]+\[?2\.0\.0\]?([^0-9.]|$)' "$CHANGELOG"; then
    pass "AC-1: $CHANGELOG has a \"## 2.0.0\" heading"
  else
    fail "AC-1: $CHANGELOG has a \"## 2.0.0\" heading"
  fi
}

# --- AC-2: SPEC.md is main's file plus lines at the top -----------------------------------
check_spec() {
  local main_file result
  # Compared with main as it was before run 28 (commit 0d61745); comparing with main itself
  # stopped working once run 28 was merged (run 29, assumptions.md A-2).
  local base=0d61745
  if ! git rev-parse --verify -q "$base^{commit}" >/dev/null; then
    skip "AC-2: no commit $base to compare $SPEC with"
    return
  fi
  main_file="$(mktemp)"
  if ! git show "$base:$SPEC" >"$main_file" 2>/dev/null; then
    rm -f "$main_file"
    fail "AC-2: $SPEC exists on main"
    return
  fi
  # Prints: "<ends-with-main yes|no> <added line count> <names SPEC-R2 yes|no>"
  result="$(python3 -I - "$main_file" "$SPEC" <<'PY'
import sys
with open(sys.argv[1], encoding="utf-8") as f:
    old = f.read().splitlines()
with open(sys.argv[2], encoding="utf-8") as f:
    new = f.read().splitlines()
ends = len(new) >= len(old) and new[len(new) - len(old):] == old
added = new[:len(new) - len(old)] if ends else []
names = any("docs/SPEC-R2.md" in line for line in added)
print("yes" if ends else "no", len(added), "yes" if names else "no")
PY
)"
  rm -f "$main_file"
  local ends added names
  read -r ends added names <<<"$result"
  if [ "$ends" = "yes" ]; then
    pass "AC-2: $SPEC ends with the whole main version (changes only at the top)"
  else
    fail "AC-2: $SPEC ends with the whole main version (changes only at the top)"
  fi
  if [ "$ends" = "yes" ] && [ "$added" -ge 1 ] && [ "$added" -le "$MAX_SPEC_LINES_ADDED" ]; then
    pass "AC-2: $SPEC adds 1 to $MAX_SPEC_LINES_ADDED lines at the top (added $added)"
  else
    fail "AC-2: $SPEC adds 1 to $MAX_SPEC_LINES_ADDED lines at the top (added ${added:-?})"
  fi
  if [ "$names" = "yes" ]; then
    pass "AC-2: a line added to $SPEC names docs/SPEC-R2.md"
  else
    fail "AC-2: a line added to $SPEC names docs/SPEC-R2.md"
  fi
}

# --- AC-3: every compose variable is in .env.example with a comment -----------------------
check_env_example() {
  if [ ! -f "$ENV_EXAMPLE" ]; then
    fail "AC-3: $ENV_EXAMPLE exists"
    return
  fi
  # ${NAME or ${NAME:-default}; comment lines and $${...} (escaped, not read from .env) skipped.
  local vars var
  vars="$(grep -Ev '^[[:space:]]*#' "$COMPOSE" \
    | grep -Eo '(^|[^$])\$\{[A-Za-z_][A-Za-z0-9_]*' | sed -E 's/.*\$\{//' | sort -u)"
  if [ -z "$vars" ]; then
    fail "AC-3: $COMPOSE reads at least one \${VAR}"
    return
  fi
  for var in $vars; do
    if ! grep -Eq "^${var}=" "$ENV_EXAMPLE"; then
      fail "AC-3: $var (read by $COMPOSE) is a \"$var=\" line in $ENV_EXAMPLE"
      continue
    fi
    # The block of consecutive non-blank lines holding VAR= must have a "#" line.
    if awk -v v="$var" '
      /^[[:space:]]*$/ { if (found && comment) ok = 1; found = 0; comment = 0; next }
      /^[[:space:]]*#/ { comment = 1 }
      index($0, v "=") == 1 { found = 1 }
      END { if (found && comment) ok = 1; exit ok ? 0 : 1 }' "$ENV_EXAMPLE"; then
      pass "AC-3: $var is in $ENV_EXAMPLE with a comment line in its group"
    else
      fail "AC-3: $var is in $ENV_EXAMPLE with a comment line in its group"
    fi
  done
}

# --- AC-4: STATUS names each run with the backlog's status word ---------------------------
check_status() {
  if [ ! -f "$STATUS" ]; then
    fail "AC-4: $STATUS exists"
    return
  fi
  local runs count num slug st
  runs="$(backlog_runs)"
  count="$(printf '%s\n' "$runs" | grep -c .)"
  # At least 28: later runs (29, run 29's A-2) add rows.
  if [ "$count" -ge 28 ]; then
    pass "AC-4: $BACKLOG has 28 run rows (01 to 28)"
  else
    fail "AC-4: $BACKLOG has 28 run rows (01 to 28) (found $count)"
  fi
  while read -r num slug st; do
    [ -n "$slug" ] || continue
    case "$st" in
      done|blocked|queued|active) ;;
      *) fail "AC-4: $slug has a known status word in $BACKLOG (got \"$st\")"; continue ;;
    esac
    # A line naming the slug (not as part of a longer name) and the status as a whole word.
    if grep -E "(^|[^A-Za-z0-9-])${slug}([^A-Za-z0-9-]|$)" "$STATUS" \
        | grep -Eiq "(^|[^A-Za-z])${st}([^A-Za-z]|$)"; then
      pass "AC-4: $STATUS names $slug as $st"
    else
      fail "AC-4: $STATUS names $slug as $st (as $BACKLOG does)"
    fi
  done <<<"$runs"
}

# --- AC-5: walkthrough index maps every done run 02 to 27 to a file -----------------------
check_walkthroughs() {
  if [ ! -f "$WALK_INDEX" ]; then
    fail "AC-5: $WALK_INDEX exists"
    return
  fi
  pass "AC-5: $WALK_INDEX exists"
  local num slug st files f ok
  while read -r num slug st; do
    [ -n "$slug" ] || continue
    [ "$st" = "done" ] || continue
    [ "$((10#$num))" -ge 2 ] && [ "$((10#$num))" -le 27 ] || continue
    ok=""
    files="$(grep -E "(^|[^A-Za-z0-9-])${slug}([^A-Za-z0-9-]|$)" "$WALK_INDEX" \
      | grep -Eo '[A-Za-z0-9_.-]+\.md' | sort -u)"
    for f in $files; do
      if [ "$f" != "README.md" ] && [ -f "$WALK_DIR/$f" ]; then
        ok="$f"
        break
      fi
    done
    if [ -n "$ok" ]; then
      pass "AC-5: $slug maps to $WALK_DIR/$ok"
    else
      fail "AC-5: $slug maps to an existing file in $WALK_DIR (line in $WALK_INDEX)"
    fi
  done <<<"$(backlog_runs)"
}

# --- AC-6: KNOWN_LIMITATIONS deferred table ----------------------------------------------
check_limitations() {
  if [ ! -f "$LIMITS" ]; then
    fail "AC-6: $LIMITS exists"
    return
  fi
  local rows
  # Table rows of the "Deferred features" section (up to the next "## " heading), header and
  # separator rows left out.
  rows="$(awk '/^## / { inside = ($0 ~ /^## Deferred features/) ; next }
    inside && /^\|/ && !/^\|[[:space:]]*-/ && !/^\|[[:space:]]*Feature[[:space:]]*\|/' "$LIMITS")"
  if [ -z "$rows" ]; then
    fail "AC-6: $LIMITS has a \"## Deferred features\" table"
    return
  fi
  pass "AC-6: $LIMITS has a \"## Deferred features\" table"
  # The feature is the first cell.
  local firsts
  firsts="$(printf '%s\n' "$rows" | awk -F'|' '{print $2}')"
  if printf '%s\n' "$firsts" | grep -Eiq 'profile'; then
    fail "AC-6: no \"Deferred features\" row for profiles (built by runs 09 and 10)"
  else
    pass "AC-6: no \"Deferred features\" row for profiles (built by runs 09 and 10)"
  fi
  if printf '%s\n' "$firsts" | grep -Eiq 'tier[[:space:]-]*schedul'; then
    fail "AC-6: no \"Deferred features\" row for tier schedules (built by run 11)"
  else
    pass "AC-6: no \"Deferred features\" row for tier schedules (built by run 11)"
  fi
  local entry feature srs
  for entry in "email|REQ-ACC-017" "password reset|REQ-ACC-026" "stripe|REQ-SUB-017" \
      "https|REQ-SEC-010"; do
    feature="${entry%%|*}"
    srs="${entry#*|}"
    if printf '%s\n' "$rows" | awk -F'|' -v f="$feature" 'tolower($2) ~ f' | grep -Fq -- "$srs"; then
      pass "AC-6: \"Deferred features\" keeps a $feature row with $srs"
    else
      fail "AC-6: \"Deferred features\" keeps a $feature row with $srs"
    fi
  done
}

# --- AC-7: ADRs and TECH_DEBT ------------------------------------------------------------
check_adr_and_debt() {
  local adr4 n
  adr4="$(ls "$ADR_DIR"/ADR-004*.md 2>/dev/null | head -n 1)"
  if [ -n "$adr4" ] && grep -Fq 'Superseded by ADR-005' "$adr4"; then
    pass "AC-7: ADR-004 says \"Superseded by ADR-005\""
  else
    fail "AC-7: ADR-004 says \"Superseded by ADR-005\""
  fi
  for n in 005 006 007 008; do
    if ls "$ADR_DIR"/ADR-"$n"*.md >/dev/null 2>&1; then
      pass "AC-7: ADR-$n exists"
    else
      fail "AC-7: ADR-$n exists"
    fi
  done
  if [ ! -f "$TECH_DEBT" ]; then
    fail "AC-7: $TECH_DEBT exists"
    return
  fi
  if grep -E '(^|[^0-9A-Za-z])TD-01([^0-9]|$)' "$TECH_DEBT" | grep -Eiq '(^|[^a-z])closed([^a-z]|$)'; then
    pass "AC-7: TD-01 is marked closed"
  else
    fail "AC-7: TD-01 is marked closed (a TD-01 line with the word \"closed\")"
  fi
  if grep -i 'CSRF' "$TECH_DEBT" | grep -Eiq 'admin'; then
    pass "AC-7: $TECH_DEBT mentions CSRF on administrator forms"
  else
    fail "AC-7: $TECH_DEBT mentions CSRF on administrator forms"
  fi
  if grep -Ei 'in[- ]memory' "$TECH_DEBT" | grep -Eiq 'rate[- ]limit'; then
    pass "AC-7: $TECH_DEBT mentions the in-memory rate limiter"
  else
    fail "AC-7: $TECH_DEBT mentions the in-memory rate limiter"
  fi
  if grep -i 'audit' "$TECH_DEBT" | grep -Ei 'append[- ]only' | grep -Eiq 'code'; then
    pass "AC-7: $TECH_DEBT mentions the audit log's code-level append-only rule"
  else
    fail "AC-7: $TECH_DEBT mentions the audit log's code-level append-only rule"
  fi
}

# --- AC-8: README names the scripts, tools and variables ---------------------------------
check_readme() {
  if [ ! -f "$README" ]; then
    fail "AC-8: $README exists"
    return
  fi
  local needle var
  for needle in verify.sh flow-check.sh demo-time-travel.sh deletion-due v1.0-demo \
      admin@gameflix.test LoadCheck; do
    if grep -Fq -- "$needle" "$README"; then
      pass "AC-8: $README mentions $needle"
    else
      fail "AC-8: $README mentions $needle"
    fi
  done
  for var in $(grep -Eo '^[A-Z_][A-Z0-9_]*=' "$ENV_EXAMPLE" | tr -d '=' | sort -u); do
    if grep -Eq "(^|[^A-Z0-9_])${var}([^A-Z0-9_]|$)" "$README"; then
      pass "AC-8: $README mentions $var (from $ENV_EXAMPLE)"
    else
      fail "AC-8: $README mentions $var (from $ENV_EXAMPLE)"
    fi
  done
}

for tool in git python3 awk grep; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "FAIL $tool is not installed"
    exit 1
  fi
done
if [ ! -f "$BACKLOG" ]; then
  echo "FAIL $BACKLOG exists"
  exit 1
fi

check_changelog
check_spec
check_env_example
check_status
check_walkthroughs
check_limitations
check_adr_and_debt
check_readme

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
