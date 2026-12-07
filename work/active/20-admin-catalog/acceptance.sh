#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 20-admin-catalog that the JUnit tests
# cannot make (spec.md contract): the four admin templates exist with a
# <main> landmark and no JavaScript, the controller carries the fixed
# 405 message, the walkthrough exists; and one live check that the
# Catalog Service refuses the admin path without a token (rule E-7).
# AC-1 to AC-3 and AC-5 are AdminGameServiceTest; AC-3 and AC-4 are
# AdminGameControllerSecurityTest; AC-6 is AdminPagesWebTest and
# ProfileCheckTest; AC-7 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/20-admin-catalog/acceptance.sh
#
# The live check needs the Compose stack running (scripts/verify.sh starts it).
# A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# .env is never read or printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

CATALOG_BASE_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
TEMPLATES="web-frontend/src/main/resources/templates/admin"
CONTROLLER="catalog-service/src/main/java/com/gameflix/catalog/AdminGameController.java"
WALKTHROUGH="docs/walkthroughs/admin-catalog.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static; spec.md "Templates"; SPEC-R2 8.3 and 8.4): admin/index.html, games.html,
# game-form.html and game.html exist, each has a <main landmark and none has a <script tag
# (no JavaScript on the admin pages).
check_templates() {
  local name file
  for name in index games game-form game; do
    file="$TEMPLATES/$name.html"
    if [ ! -f "$file" ]; then
      fail "contract: $file exists"
      continue
    fi
    pass "contract: $file exists"
    if grep -q '<main' "$file"; then
      pass "contract: $file has a <main> landmark"
    else
      fail "contract: $file has a <main> landmark"
    fi
    if grep -qi '<script' "$file"; then
      fail "contract: $file has no <script>"
    else
      pass "contract: $file has no <script>"
    fi
  done
}

# AC-3 (static; REQ-ADM-012): AdminGameController answers DELETE of a game with the fixed message.
check_delete_message() {
  if grep -q 'Games cannot be deleted. Archive the game instead.' "$CONTROLLER" 2>/dev/null; then
    pass "AC-3: $CONTROLLER has the 405 message"
  else
    fail "AC-3: $CONTROLLER has the 405 message"
  fi
}

# Records (static; docs/conventions.md): the walkthrough of an admin request exists.
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# Live (AC-4; rule E-7): GET /api/v1/admin/games without a token is 401. SKIP when the Catalog
# Service is not reachable.
check_live_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$CATALOG_BASE_URL/api/v1/admin/games")"
  if [ "$status" = "000" ]; then
    skip "live: $CATALOG_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live: GET /api/v1/admin/games without a token is 401"
  else
    fail "live: GET /api/v1/admin/games without a token is 401 (got $status)"
  fi
}

check_templates
check_delete_message
check_walkthrough
check_live_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
