#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 18-sessions-and-heartbeat that the JUnit
# tests cannot make (spec.md contract): the V6 migration columns, the
# heartbeat script's size, the play page loading it, the walkthrough;
# and live checks that the heartbeat endpoint refuses a request without
# a token and that the frontend serves the script.
# AC-1 to AC-3 are EntitlementServiceTest, LifecycleJobTest and
# SessionHeartbeatControllerTest; AC-4 is PlayHeartbeatTest,
# SessionsPagesWebTest and HeartbeatScriptTest; AC-5 is flow-check.sh
# plus scripts/verify.sh.
#
#   work/active/18-sessions-and-heartbeat/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# .env is never read or printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

SUBSCRIPTION_BASE_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
WEB_BASE_URL="${WEB_BASE_URL:-http://localhost:8081}"
MIGRATION="subscription-service/src/main/resources/db/migration/V6__session_profile_device.sql"
SCRIPT="web-frontend/src/main/resources/static/js/heartbeat.js"
PLAY_TEMPLATE="web-frontend/src/main/resources/templates/play.html"
WALKTHROUGH="docs/walkthroughs/sessions-and-heartbeat.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static; idea.md Constraints, SPEC-R2 7.6): V6__session_profile_device.sql exists and
# adds profile_id, device and end_reason to play_session.
check_migration() {
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists"
    return
  fi
  pass "contract: $MIGRATION exists"
  local column
  for column in profile_id device end_reason; do
    if grep -q "$column" "$MIGRATION"; then
      pass "contract: V6 adds column $column"
    else
      fail "contract: V6 adds column $column"
    fi
  done
}

# AC-4 (static; idea.md "Done when" 7): heartbeat.js exists and `wc -l` is under 40.
check_script_size() {
  if [ ! -f "$SCRIPT" ]; then
    fail "AC-4: $SCRIPT exists"
    return
  fi
  pass "AC-4: $SCRIPT exists"
  local lines
  lines="$(wc -l < "$SCRIPT" | tr -d ' ')"
  if [ "$lines" -lt 40 ]; then
    pass "AC-4: heartbeat.js has $lines lines (under 40)"
  else
    fail "AC-4: heartbeat.js has $lines lines (must be under 40)"
  fi
}

# AC-4 (static; contract play.html): the play page references /js/heartbeat.js.
check_play_template() {
  if grep -q '/js/heartbeat.js' "$PLAY_TEMPLATE" 2>/dev/null; then
    pass "AC-4: play.html references /js/heartbeat.js"
  else
    fail "AC-4: play.html references /js/heartbeat.js"
  fi
}

# Records (static): the walkthrough of a session with heartbeats exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-1 (live; SECURITY): POST /api/v1/sessions/1/heartbeat without a token is 401. SKIP when the
# Subscription Service is not reachable.
check_live_heartbeat_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' -X POST \
    "$SUBSCRIPTION_BASE_URL/api/v1/sessions/1/heartbeat")"
  if [ "$status" = "000" ]; then
    skip "live AC-1: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-1: POST /api/v1/sessions/1/heartbeat without a token is 401"
  else
    fail "live AC-1: POST /api/v1/sessions/1/heartbeat without a token is 401 (got $status)"
  fi
}

# AC-4 (live): the frontend serves GET /js/heartbeat.js with 200. SKIP when the frontend is not
# reachable.
check_live_script_served() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$WEB_BASE_URL/js/heartbeat.js")"
  if [ "$status" = "000" ]; then
    skip "live AC-4: $WEB_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "200" ]; then
    pass "live AC-4: GET /js/heartbeat.js is 200"
  else
    fail "live AC-4: GET /js/heartbeat.js is 200 (got $status)"
  fi
}

check_migration
check_script_size
check_play_template
check_walkthrough
check_live_heartbeat_no_token
check_live_script_served

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
