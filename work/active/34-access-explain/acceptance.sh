#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 34-access-explain (spec.md AC-1 static part,
# AC-6 static part, AC-7, and a live 401 check for AC-5).
#   AC-1  every expect_* line of main's scripts/flow-check.sh is still
#         in it (spaces trimmed). The rest of AC-1 is scripts/verify.sh
#         (which runs the API contract test).
#   AC-6  scripts/flow-check.sh defines check_access_check, calls it
#         after check_game_by_plan, and the function mentions
#         access-check, TIER_TOO_LOW and "allowed":true.
#   AC-7  subscription-service/schema.sql shows display_name on
#         region_currency; docs/walkthroughs/access-check.md exists;
#         docs/api/subscription.openapi.json lists /api/v1/access-check.
#   AC-5 live (SKIP when the Subscription Service does not answer):
#         GET /api/v1/access-check?gameId=1 without a token is 401.
# AC-2 to AC-4 and the rest of AC-5 are subscription-service tests
# (AccessExplainTest, AccessCheckControllerTest).
#
#   work/active/34-access-explain/acceptance.sh
#
# Needs bash, git, grep, sed, awk and curl. Never starts or stops the
# Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
SCHEMA="subscription-service/schema.sql"
WALKTHROUGH="docs/walkthroughs/access-check.md"
OPENAPI="docs/api/subscription.openapi.json"
SUBSCRIPTION_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"

PASSED=0
FAILED=0
SKIPPED=0

# One temporary folder for the live answers, removed on exit.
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

# --- AC-6: the flow check has check_access_check --------------------------------------------
check_flow_additions() {
  local flow body by_plan_line access_line
  flow="$(cat "$FLOW_CHECK")"

  # The function's definition line.
  if grep -Eq '^check_access_check\(\)[[:space:]]*\{' <<< "$flow"; then
    pass "AC-6: $FLOW_CHECK defines check_access_check"
  else
    fail "AC-6: $FLOW_CHECK defines check_access_check"
    return
  fi

  # The call lines: a line that is only the function name (spaces trimmed), outside definitions.
  by_plan_line="$(grep -nxE '[[:space:]]*check_game_by_plan[[:space:]]*' <<< "$flow" | head -n 1 | cut -d: -f1)"
  access_line="$(grep -nxE '[[:space:]]*check_access_check[[:space:]]*' <<< "$flow" | head -n 1 | cut -d: -f1)"
  if [ -n "$by_plan_line" ] && [ -n "$access_line" ] && [ "$access_line" -gt "$by_plan_line" ]; then
    pass "AC-6: check_access_check is called after check_game_by_plan"
  else
    fail "AC-6: check_access_check is called after check_game_by_plan (lines: '${by_plan_line}' and '${access_line}')"
  fi

  # The function's body: from its definition to the first line that is only "}".
  body="$(awk '/^check_access_check\(\)/ { inside = 1 } inside { print } inside && /^}/ { exit }' "$FLOW_CHECK")"
  expect_contains "AC-6: check_access_check calls access-check" "$body" "access-check"
  expect_contains "AC-6: check_access_check expects TIER_TOO_LOW" "$body" "TIER_TOO_LOW"
  # Backslashes removed first: the needle may be written '"allowed":true' or "\"allowed\":true".
  expect_contains "AC-6: check_access_check expects \"allowed\":true" "$(tr -d '\\' <<< "$body")" '"allowed":true'
}

# --- AC-7: schema, walkthrough and API contract -------------------------------------------
check_records() {
  local table
  if [ ! -f "$SCHEMA" ]; then
    fail "AC-7: $SCHEMA exists"
  else
    # The CREATE TABLE block of region_currency, up to its closing ") ENGINE" line.
    table="$(awk '/CREATE TABLE `region_currency`/ { inside = 1 } inside { print } inside && /^\)/ { exit }' "$SCHEMA")"
    expect_contains "AC-7: $SCHEMA shows display_name on region_currency" "$table" '`display_name`'
  fi

  if [ -s "$WALKTHROUGH" ]; then
    pass "AC-7: $WALKTHROUGH exists and is not empty"
  else
    fail "AC-7: $WALKTHROUGH exists and is not empty"
  fi

  if [ ! -f "$OPENAPI" ]; then
    fail "AC-7: $OPENAPI exists"
    return
  fi
  local contract
  contract="$(cat "$OPENAPI")"
  expect_contains "AC-7: $OPENAPI lists /api/v1/access-check" "$contract" '"/api/v1/access-check"'
  expect_contains "AC-7: $OPENAPI has operationId checkAccess" "$contract" '"checkAccess"'
}

# --- AC-5 live: no token is 401 ------------------------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$SUBSCRIPTION_URL/actuator/health"; then
    skip "AC-5 live: the Subscription Service does not answer at $SUBSCRIPTION_URL (stack down)"
    return
  fi
  local code
  code="$(curl -s -o "$TMP_DIR/no-token.json" -w '%{http_code}' --max-time 20 \
    "$SUBSCRIPTION_URL/api/v1/access-check?gameId=1")"
  if [ "$code" = "401" ]; then
    pass "AC-5 live: GET /api/v1/access-check?gameId=1 without a token is 401"
  else
    fail "AC-5 live: GET /api/v1/access-check?gameId=1 without a token is 401 (got $code)"
  fi
}

check_flow_unchanged
check_flow_additions
check_records
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
