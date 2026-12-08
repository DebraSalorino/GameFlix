#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 35-game-page (spec.md AC-1 static part,
# AC-7 static part, AC-8, AC-9, and a live signed-out check).
#   AC-1  every expect_* line of main's scripts/flow-check.sh is still
#         in it (spaces trimmed). The rest of AC-1 is scripts/verify.sh.
#   AC-7  scripts/flow-check.sh has an expect_* line with the needle
#         "Your access" (quoted, so the grace banner's "Your access
#         ends on" does not count) and one with "Premium covers this
#         game".
#   AC-8  docs/evidence/screens/35-game-page/game-1.png is not empty;
#         docs/evidence/a11y/35-game-page/gate-result.txt says PASS.
#   AC-9  game.html has one <h1, no style attribute and no <script; it
#         uses gf-panel and gf-access-list; gameflix.css has the
#         "Game page" and "Access checklist" sections and .gf-access-list.
#   Live (SKIP when the web frontend does not answer):
#         /games/1 signed out has one <h1 and no "Your access".
# AC-2 to AC-6 are JUnit tests (web-frontend GamePageWebTest,
# catalog-service GameServiceTest detail_*LeavingOn).
#
#   work/active/35-game-page/acceptance.sh
#
# Needs bash, git, grep, sed, awk and curl. Never starts or stops the
# Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
GAME_TEMPLATE="web-frontend/src/main/resources/templates/game.html"
STYLESHEET="web-frontend/src/main/resources/static/css/gameflix.css"
SCREENSHOT="docs/evidence/screens/35-game-page/game-1.png"
GATE_RESULT="docs/evidence/a11y/35-game-page/gate-result.txt"
WEB_URL="${WEB_BASE_URL:-http://localhost:8081}"

PASSED=0
FAILED=0
SKIPPED=0

# One temporary folder for the pages fetched in the live part, removed on exit.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR:?}"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# PASS when the text holds the fixed string, FAIL otherwise. A here-string, not "printf | grep -q":
# with pipefail, grep -q stopping early can make printf fail with SIGPIPE (run 30, A-4).
expect_contains() {
  local name="$1" haystack="$2" needle="$3"
  if grep -Fq -- "$needle" <<< "$haystack"; then
    pass "$name"
  else
    fail "$name (missing \"$needle\")"
  fi
}

# PASS when the text does not hold the fixed string.
expect_absent() {
  local name="$1" haystack="$2" needle="$3"
  if grep -Fq -- "$needle" <<< "$haystack"; then
    fail "$name (found \"$needle\")"
  else
    pass "$name"
  fi
}

# PASS when the text holds exactly one "<h1".
expect_one_h1() {
  local name="$1" haystack="$2" count
  count="$(grep -o '<h1' <<< "$haystack" | grep -c .)"
  if [ "$count" -eq 1 ]; then
    pass "$name"
  else
    fail "$name (found $count)"
  fi
}

# --- AC-1: the flow check keeps every check it had ---------------------------------------
check_flow_unchanged() {
  if ! git cat-file -e "main:$FLOW_CHECK" 2>/dev/null; then
    fail "AC-1: $FLOW_CHECK exists on main"
    return
  fi
  # Every line of main's flow-check that starts (after spaces) with expect_, spaces trimmed.
  local old_lines current missing line count
  old_lines="$(git show "main:$FLOW_CHECK" | grep -E '^[[:space:]]*expect_' | sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//')"
  current="$(sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//' "$FLOW_CHECK")"
  count="$(grep -c . <<< "$old_lines")"
  missing=0
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    if ! grep -Fxq -- "$line" <<< "$current"; then
      echo "      missing: $line"
      missing=$((missing + 1))
    fi
  done <<< "$old_lines"
  if [ "$missing" -eq 0 ]; then
    pass "AC-1: all $count expect_* lines of main's $FLOW_CHECK are still in it"
  else
    fail "AC-1: all $count expect_* lines of main's $FLOW_CHECK are still in it ($missing missing)"
  fi
}

# --- AC-7: the flow check looks for the checklist on the Premium user's game page ---------
check_flow_additions() {
  local expect_lines
  # Only the expect_* lines count: a comment naming the text proves nothing.
  expect_lines="$(grep -E '^[[:space:]]*expect_' "$FLOW_CHECK")"
  # Quoted needle: the grace banner line ("Your access ends on") must not satisfy this.
  expect_contains "AC-7: $FLOW_CHECK has an expect_* line for \"Your access\"" "$expect_lines" '"Your access"'
  expect_contains "AC-7: $FLOW_CHECK has an expect_* line for \"Premium covers this game\"" \
    "$expect_lines" "Premium covers this game"
}

# --- AC-8: screenshot and the accessibility gate -----------------------------------------
check_evidence() {
  if [ -s "$SCREENSHOT" ]; then
    pass "AC-8: $SCREENSHOT exists and is not empty"
  else
    fail "AC-8: $SCREENSHOT exists and is not empty"
  fi
  if [ ! -f "$GATE_RESULT" ]; then
    fail "AC-8: $GATE_RESULT exists"
    return
  fi
  if grep -Fq 'PASS' "$GATE_RESULT"; then
    pass "AC-8: $GATE_RESULT says PASS"
  else
    fail "AC-8: $GATE_RESULT says PASS"
  fi
}

# --- AC-9: the template and the stylesheet -----------------------------------------------
check_template() {
  local text css
  if [ ! -f "$GAME_TEMPLATE" ]; then
    fail "AC-9: $GAME_TEMPLATE exists"
    return
  fi
  text="$(cat "$GAME_TEMPLATE")"
  expect_one_h1 "AC-9: $GAME_TEMPLATE has exactly one <h1" "$text"
  if grep -Eq '[[:space:]]style="' <<< "$text"; then
    fail "AC-9: $GAME_TEMPLATE has no style attribute"
  else
    pass "AC-9: $GAME_TEMPLATE has no style attribute"
  fi
  expect_absent "AC-9: $GAME_TEMPLATE has no <script" "$text" "<script"
  expect_contains "AC-9: $GAME_TEMPLATE uses gf-panel (spec.md \"Page\")" "$text" "gf-panel"
  expect_contains "AC-9: $GAME_TEMPLATE uses gf-access-list (spec.md \"Page\")" "$text" "gf-access-list"
  expect_contains "AC-9: $GAME_TEMPLATE uses the cover-card fragment" "$text" "fragments :: cover-card"

  if [ ! -f "$STYLESHEET" ]; then
    fail "AC-9: $STYLESHEET exists"
    return
  fi
  css="$(cat "$STYLESHEET")"
  expect_contains "AC-9: $STYLESHEET has a \"Game page\" section" "$css" "Game page"
  expect_contains "AC-9: $STYLESHEET has an \"Access checklist\" section" "$css" "Access checklist"
  expect_contains "AC-9: $STYLESHEET styles .gf-access-list" "$css" ".gf-access-list"
}

# --- Live: the running web frontend, signed out ------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$WEB_URL/"; then
    skip "live: the web frontend does not answer at $WEB_URL (stack down)"
    return
  fi
  local game
  curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/games/1" > "$TMP_DIR/game-1.html"
  game="$(cat "$TMP_DIR/game-1.html")"
  expect_one_h1 "live: /games/1 signed out has exactly one <h1" "$game"
  expect_absent "live: /games/1 signed out has no \"Your access\"" "$game" "Your access"
}

check_flow_unchanged
check_flow_additions
check_evidence
check_template
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
