#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 33-catalog-page (spec.md AC-1 static part,
# AC-6, AC-7, AC-8 template part).
#   AC-1  every expect_* line of main's scripts/flow-check.sh is still
#         in it (spaces trimmed). The rest of AC-1 is scripts/verify.sh.
#   AC-6  scripts/flow-check.sh checks "New on GameFlix", "Last chance
#         to play", "All games" on the home page, and that /?q=embr has
#         no gf-hero. Live (SKIP when the web frontend does not answer):
#         / contains the three headings and aria-current="true";
#         /?q=embr shows Ember Wastes Run and no gf-hero.
#   AC-7  docs/evidence/screens/33-catalog-page/home.png is not empty;
#         docs/evidence/a11y/33-catalog-page/gate-result.txt says PASS.
#   AC-8  templates/index.html and templates/fragments.html have no
#         style attribute and no <script; fragments.html defines the
#         cover-card fragment.
# AC-2 to AC-5 and the page part of AC-8 are web-frontend tests
# (CatalogHomeWebTest, CoverCardWebTest, CatalogTemplateFilesTest).
#
#   work/active/33-catalog-page/acceptance.sh
#
# Needs bash, git, grep, sed and curl. Never starts or stops the Compose
# stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
TEMPLATES="web-frontend/src/main/resources/templates"
SCREENSHOT="docs/evidence/screens/33-catalog-page/home.png"
GATE_RESULT="docs/evidence/a11y/33-catalog-page/gate-result.txt"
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

# --- AC-6: the flow check has the new catalog checks ------------------------------------
check_flow_additions() {
  local flow
  flow="$(cat "$FLOW_CHECK")"
  expect_contains "AC-6: $FLOW_CHECK checks \"New on GameFlix\"" "$flow" "New on GameFlix"
  expect_contains "AC-6: $FLOW_CHECK checks \"Last chance to play\"" "$flow" "Last chance to play"
  expect_contains "AC-6: $FLOW_CHECK checks \"All games\"" "$flow" "All games"
  # The search page must be checked for the absence of the hero: a line naming gf-hero, and the
  # ?q=embr page fetched in the flow check (main already fetches it for the typo check).
  expect_contains "AC-6: $FLOW_CHECK checks for gf-hero" "$flow" "gf-hero"
  expect_contains "AC-6: $FLOW_CHECK fetches /?q=embr" "$flow" '?q=embr"'
}

# --- AC-6 live: the running web frontend ---------------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$WEB_URL/"; then
    skip "AC-6 live: the web frontend does not answer at $WEB_URL (stack down)"
    return
  fi
  local home search
  curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/" > "$TMP_DIR/home.html"
  curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/?q=embr" > "$TMP_DIR/search.html"
  home="$(cat "$TMP_DIR/home.html")"
  search="$(cat "$TMP_DIR/search.html")"
  expect_contains "AC-6 live: / contains \"New on GameFlix\" (needs this run deployed)" "$home" "New on GameFlix"
  expect_contains "AC-6 live: / contains \"Last chance to play\" (needs this run deployed)" "$home" "Last chance to play"
  expect_contains "AC-6 live: / contains \"All games\" (needs this run deployed)" "$home" "All games"
  expect_contains "AC-6 live: / has a chip with aria-current=\"true\" (needs this run deployed)" "$home" 'aria-current="true"'
  expect_contains "AC-6 live: /?q=embr shows Ember Wastes Run" "$search" "Ember Wastes Run"
  expect_absent "AC-6 live: /?q=embr has no gf-hero" "$search" "gf-hero"
}

# --- AC-7: screenshots and the accessibility gate ----------------------------------------
check_evidence() {
  if [ -s "$SCREENSHOT" ]; then
    pass "AC-7: $SCREENSHOT exists and is not empty"
  else
    fail "AC-7: $SCREENSHOT exists and is not empty"
  fi
  if [ ! -f "$GATE_RESULT" ]; then
    fail "AC-7: $GATE_RESULT exists"
    return
  fi
  if grep -Fq 'PASS' "$GATE_RESULT"; then
    pass "AC-7: $GATE_RESULT says PASS"
  else
    fail "AC-7: $GATE_RESULT says PASS"
  fi
}

# --- AC-8: the templates have no inline styles and no JavaScript -------------------------
check_templates() {
  local file text
  for file in "$TEMPLATES/index.html" "$TEMPLATES/fragments.html"; do
    if [ ! -f "$file" ]; then
      fail "AC-8: $file exists"
      continue
    fi
    text="$(cat "$file")"
    if grep -Eq '[[:space:]]style="' <<< "$text"; then
      fail "AC-8: $file has no style attribute"
    else
      pass "AC-8: $file has no style attribute"
    fi
    expect_absent "AC-8: $file has no <script" "$text" "<script"
  done
  text="$(cat "$TEMPLATES/fragments.html" 2>/dev/null)"
  expect_contains "AC-8: fragments.html defines the cover-card fragment" "$text" 'th:fragment="cover-card('
}

check_flow_unchanged
check_flow_additions
check_evidence
check_templates
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
