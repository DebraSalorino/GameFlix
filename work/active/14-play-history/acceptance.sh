#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 14-play-history that the JUnit tests cannot
# make (spec.md contract: the V5 migration, the Compose wiring of Auth to
# Catalog, the history template and the walkthrough; live checks against
# the running Catalog and web frontend). AC-1 to AC-3 are
# PlayHistoryServiceTest, PlayHistoryControllerSecurityTest and
# PopularGamesJsonTest; AC-4 is ProfileServiceTest and ProfileApiTests;
# AC-5 is HistoryPagesTest, HistoryPagesWebTest and PopularOnHomeWebTest;
# AC-6 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/14-play-history/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written and .env is never read: the live checks are GETs
# without a token.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

CATALOG_BASE_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
WEB_BASE_URL="${WEB_BASE_URL:-http://localhost:8081}"
MIGRATION="catalog-service/src/main/resources/db/migration/V5__play_history.sql"
TEMPLATES="web-frontend/src/main/resources/templates"
WALKTHROUGH="docs/walkthroughs/play-history.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static): V5__play_history.sql creates table `play_history` with the
# composite primary key (`profile_id`, `game_id`). Spaces and letter case are ignored.
check_migration() {
  local flat
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists"
    return
  fi
  pass "contract: $MIGRATION exists"
  # One line, no spaces, upper case, so formatting does not matter.
  flat="$(tr -d ' \t\r\n' < "$MIGRATION" | tr '[:lower:]' '[:upper:]')"
  if echo "$flat" | grep -q 'CREATETABLE`PLAY_HISTORY`'; then
    pass "contract: V5 creates table \`play_history\`"
  else
    fail "contract: V5 creates table \`play_history\`"
  fi
  if echo "$flat" | grep -q 'PRIMARYKEY(`PROFILE_ID`,`GAME_ID`)'; then
    pass "contract: V5 primary key (\`profile_id\`, \`game_id\`)"
  else
    fail "contract: V5 primary key (\`profile_id\`, \`game_id\`)"
  fi
}

# Contract (static): in compose.yaml the auth-service block sets CATALOG_BASE_URL
# and has no depends_on entry for catalog-service (Auth must start without Catalog).
check_compose() {
  local block
  # The auth-service block: from "  auth-service:" up to the next two-space-indented service name.
  block="$(awk '/^  auth-service:[[:space:]]*$/ {inside=1; print; next}
                inside && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ {inside=0}
                inside {print}' compose.yaml)"
  if [ -z "$block" ]; then
    fail "contract: compose.yaml has an auth-service block"
    return
  fi
  if echo "$block" | grep -q 'CATALOG_BASE_URL:[[:space:]]*http://catalog-service:8082'; then
    pass "contract: compose auth-service sets CATALOG_BASE_URL: http://catalog-service:8082"
  else
    fail "contract: compose auth-service sets CATALOG_BASE_URL: http://catalog-service:8082"
  fi
  # A depends_on entry is a line that is only "catalog-service:" (the URL value has ":8082" after it).
  if echo "$block" | grep -Eq '^[[:space:]]+(- )?catalog-service:?[[:space:]]*$'; then
    fail "contract: compose auth-service has no depends_on catalog-service"
  else
    pass "contract: compose auth-service has no depends_on catalog-service"
  fi
}

# AC-5 (static): templates/history.html exists, has a <main landmark and no JavaScript.
check_history_template() {
  local file="$TEMPLATES/history.html"
  if [ ! -f "$file" ]; then
    fail "AC-5: $file exists"
    return
  fi
  pass "AC-5: $file exists"
  if grep -q '<main' "$file"; then
    pass "AC-5: history.html has a <main> landmark"
  else
    fail "AC-5: history.html has a <main> landmark"
  fi
  if grep -qi '<script' "$file"; then
    fail "AC-5: history.html has no <script>"
  else
    pass "AC-5: history.html has no <script>"
  fi
}

# Records (static): the walkthrough of one play-history request exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-2 (live): GET /api/v1/games/popular without a token is 200 and a JSON array of at most 4.
check_live_popular() {
  local body status count
  body="$(curl -s --max-time 10 -w '\n%{http_code}' "$CATALOG_BASE_URL/api/v1/games/popular")"
  status="$(echo "$body" | tail -n 1)"
  body="$(echo "$body" | sed '$d')"
  if [ "$status" = "000" ]; then
    skip "live AC-2: $CATALOG_BASE_URL not reachable (start the stack)"
    return
  fi
  if [ "$status" != "200" ]; then
    fail "live AC-2: GET /api/v1/games/popular is 200 (got $status)"
    return
  fi
  # Count the array's elements; prints -1 if the body is not a JSON array.
  count="$(echo "$body" | python3 -I -c 'import json,sys
try:
    data = json.load(sys.stdin)
    print(len(data) if isinstance(data, list) else -1)
except ValueError:
    print(-1)')"
  if [ "$count" -ge 0 ] 2>/dev/null && [ "$count" -le 4 ]; then
    pass "live AC-2: GET /api/v1/games/popular is 200 with a JSON array of $count (at most 4)"
  else
    fail "live AC-2: GET /api/v1/games/popular is a JSON array of at most 4 (count $count)"
  fi
}

# AC-5 (live): the no-results page for "xyz" shows "Popular on GameFlix".
check_live_home_popular() {
  local body status
  body="$(curl -s --max-time 10 -w '\n%{http_code}' "$WEB_BASE_URL/?q=xyz")"
  status="$(echo "$body" | tail -n 1)"
  if [ "$status" = "000" ]; then
    skip "live AC-5: $WEB_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "200" ] && echo "$body" | grep -q 'Popular on GameFlix'; then
    pass "live AC-5: GET /?q=xyz shows \"Popular on GameFlix\""
  else
    fail "live AC-5: GET /?q=xyz shows \"Popular on GameFlix\" (status $status)"
  fi
}

# AC-1 (live): GET /api/v1/play-history without a token is refused with 401.
check_live_history_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$CATALOG_BASE_URL/api/v1/play-history")"
  if [ "$status" = "000" ]; then
    skip "live AC-1: $CATALOG_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-1: GET /api/v1/play-history without a token is 401"
  else
    fail "live AC-1: GET /api/v1/play-history without a token is 401 (got $status)"
  fi
}

check_migration
check_compose
check_history_template
check_walkthrough
check_live_popular
check_live_home_popular
check_live_history_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
