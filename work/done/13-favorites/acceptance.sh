#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 13-favorites that the JUnit tests cannot make
# (spec.md contract: the V4 migration, the favorites template, the
# navigation link and the walkthrough; a live 401 against the running
# Catalog). AC-1 and AC-2 are FavoriteServiceTest and
# FavoriteControllerSecurityTest; AC-3 and AC-4 are FavoritePagesTest,
# FavoritePagesWebTest and FavoriteButtonsWebTest; AC-5 is flow-check.sh
# plus scripts/verify.sh.
#
#   work/active/13-favorites/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written and .env is never read: the live check is one GET
# without a token.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

CATALOG_BASE_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
MIGRATION="catalog-service/src/main/resources/db/migration/V4__favorite.sql"
TEMPLATES="web-frontend/src/main/resources/templates"
WALKTHROUGH="docs/walkthroughs/favorites.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static): V4__favorite.sql creates table `favorite` with the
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
  if echo "$flat" | grep -q 'CREATETABLE`FAVORITE`'; then
    pass "contract: V4 creates table \`favorite\`"
  else
    fail "contract: V4 creates table \`favorite\`"
  fi
  if echo "$flat" | grep -q 'PRIMARYKEY(`PROFILE_ID`,`GAME_ID`)'; then
    pass "contract: V4 primary key (\`profile_id\`, \`game_id\`)"
  else
    fail "contract: V4 primary key (\`profile_id\`, \`game_id\`)"
  fi
}

# AC-3 (static): templates/favorites.html exists, has a <main landmark and no JavaScript.
check_favorites_template() {
  local file="$TEMPLATES/favorites.html"
  if [ ! -f "$file" ]; then
    fail "AC-3: $file exists"
    return
  fi
  pass "AC-3: $file exists"
  if grep -q '<main' "$file"; then
    pass "AC-3: favorites.html has a <main> landmark"
  else
    fail "AC-3: favorites.html has a <main> landmark"
  fi
  if grep -qi '<script' "$file"; then
    fail "AC-3: favorites.html has no <script>"
  else
    pass "AC-3: favorites.html has no <script>"
  fi
}

# AC-4 (static): the shared navigation links to /favorites.
check_navigation_link() {
  if grep -q 'th:href="@{/favorites}"' "$TEMPLATES/fragments.html"; then
    pass "AC-4: fragments.html links to /favorites"
  else
    fail "AC-4: fragments.html links to /favorites (th:href=\"@{/favorites}\")"
  fi
}

# Records (static): the walkthrough of one favorites request exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-2 (live): GET /api/v1/favorites without a token is refused with 401.
check_live_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$CATALOG_BASE_URL/api/v1/favorites")"
  if [ "$status" = "000" ]; then
    skip "live AC-2: $CATALOG_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-2: GET /api/v1/favorites without a token is 401"
  else
    fail "live AC-2: GET /api/v1/favorites without a token is 401 (got $status)"
  fi
}

check_migration
check_favorites_template
check_navigation_link
check_walkthrough
check_live_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
