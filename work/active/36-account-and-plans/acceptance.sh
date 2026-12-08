#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 36-account-and-plans (spec.md AC-1 static
# part, AC-8, AC-9, AC-10, and a live check of /plans).
#   AC-1  every expect_* line of main's scripts/flow-check.sh is still
#         in it (spaces trimmed). The rest of AC-1 is scripts/verify.sh.
#   AC-8  none of the twelve templates has a style attribute.
#   AC-9  docs/evidence/a11y/36-account-and-plans/gate-result.txt says
#         PASS; docs/evidence/screens/36-account-and-plans/plans.png is
#         not empty.
#   AC-10 docs/STATUS.md has a heading "For Debra to check in a browser"
#         whose section names /plans, /account, /profiles, /favorites
#         and /history.
#   Live (SKIP when the web frontend does not answer):
#         /plans has three section tags with the class gf-plan.
# AC-2 to AC-7 are JUnit tests (web-frontend SubscriberPagesDesignTest,
# PlayPageDesignTest, SubscriberTemplateFilesTest).
#
#   work/active/36-account-and-plans/acceptance.sh
#
# Needs bash, git, grep, sed, awk and curl. Never starts or stops the
# Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
TEMPLATE_DIR="web-frontend/src/main/resources/templates"
TEMPLATES="plans checkout upgrade pay payment cancel-confirm account profiles account-profiles favorites history play"
SCREENSHOT="docs/evidence/screens/36-account-and-plans/plans.png"
GATE_RESULT="docs/evidence/a11y/36-account-and-plans/gate-result.txt"
STATUS_FILE="docs/STATUS.md"
STATUS_HEADING="For Debra to check in a browser"
STATUS_PAGES="/plans /account /profiles /favorites /history"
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

# --- AC-8: no style attribute in the twelve templates ------------------------------------
check_no_inline_style() {
  local name file
  for name in $TEMPLATES; do
    file="$TEMPLATE_DIR/$name.html"
    if [ ! -f "$file" ]; then
      fail "AC-8: $file exists"
      continue
    fi
    # A style attribute: " style=" after a space or tab (th:style does not match).
    if grep -Eq '[[:space:]]style="' "$file"; then
      fail "AC-8: $file has no style attribute"
    else
      pass "AC-8: $file has no style attribute"
    fi
  done
}

# --- AC-9: the accessibility gate and the screenshot -------------------------------------
check_evidence() {
  if [ ! -f "$GATE_RESULT" ]; then
    fail "AC-9: $GATE_RESULT exists"
  elif grep -Fq 'PASS' "$GATE_RESULT"; then
    pass "AC-9: $GATE_RESULT says PASS"
  else
    fail "AC-9: $GATE_RESULT says PASS"
  fi
  if [ -s "$SCREENSHOT" ]; then
    pass "AC-9: $SCREENSHOT exists and is not empty"
  else
    fail "AC-9: $SCREENSHOT exists and is not empty"
  fi
}

# --- AC-10: STATUS.md lists the pages for Debra's browser check --------------------------
check_status() {
  if [ ! -f "$STATUS_FILE" ]; then
    fail "AC-10: $STATUS_FILE exists"
    return
  fi
  # The section: from a heading line (#...) holding the heading text up to the next heading
  # of the same or a higher level, so pages named elsewhere in the file do not count.
  local section page
  section="$(awk -v wanted="$STATUS_HEADING" '
    /^#+[[:space:]]/ {
      level = index($0, " ") - 1
      if (inside && level <= start_level) { inside = 0 }
      if (!inside && index($0, wanted) > 0) { inside = 1; start_level = level; next }
    }
    inside { print }
  ' "$STATUS_FILE")"
  if [ -z "$section" ]; then
    fail "AC-10: $STATUS_FILE has a heading \"$STATUS_HEADING\" with text under it"
    return
  fi
  pass "AC-10: $STATUS_FILE has a heading \"$STATUS_HEADING\" with text under it"
  for page in $STATUS_PAGES; do
    # The path followed by something other than more path ("/account" must not be satisfied
    # by "/account/profiles" alone).
    if grep -Eq -- "${page}([^/a-z-]|\$)" <<< "$section"; then
      pass "AC-10: \"$STATUS_HEADING\" names $page"
    else
      fail "AC-10: \"$STATUS_HEADING\" names $page"
    fi
  done
}

# --- Live: the running web frontend, signed out ------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$WEB_URL/"; then
    skip "live: the web frontend does not answer at $WEB_URL (stack down)"
    return
  fi
  local plans count
  curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/plans" > "$TMP_DIR/plans.html"
  plans="$(cat "$TMP_DIR/plans.html")"
  # Section tags whose class list holds the word gf-plan (not gf-plans, not gf-plan-current).
  count="$(grep -oE '<section[^>]*class="[^"]*"' <<< "$plans" \
    | grep -cE 'class="([^"]*[[:space:]])?gf-plan([[:space:]][^"]*)?"')"
  if [ "$count" -eq 3 ]; then
    pass "live: /plans has three section.gf-plan panels"
  else
    fail "live: /plans has three section.gf-plan panels (found $count)"
  fi
}

check_flow_unchanged
check_no_inline_style
check_evidence
check_status
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
