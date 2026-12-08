#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 24-account-deletion that the JUnit tests
# cannot make (spec.md contract): the contract files exist, the V10
# migration adds the three users columns, ADR-008 exists, Auth's
# SecurityConfig permits /api/v1/account-recovery, Auth has
# gameflix.deletion.recovery-days=14, demo-time-travel.sh has the
# deletion-due action, flow-check.sh has the /account/delete and
# /account/recover steps, KNOWN_LIMITATIONS records the 15-minute access
# token after deletion, the three new templates have a <main> landmark
# and no JavaScript, the walkthrough and the decision row exist; and live
# checks that the internal deletes refuse a USER token (403) and no token
# (401), and that a bogus recovery code is 400 with the fixed message.
# AC-1 to AC-5 are the JUnit tests (UserDataServiceTest and
# InternalUserDataControllerSecurityTest in Catalog and Subscription;
# AccountDeletionServiceTest, DeletedAccountLoginTest,
# SubscriptionClientDeletionTest, CatalogClientDeletionTest,
# AccountDeletionApiTests in Auth; AccountDeletionPagesWebTest and
# AccountCancelWebTest in the web tier); AC-6 is flow-check.sh plus
# scripts/verify.sh.
#
#   work/active/24-account-deletion/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it);
# AUTH_BASE_URL, CATALOG_BASE_URL and SUBSCRIPTION_BASE_URL override the
# default URLs. A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live checks register one throwaway user (unique name); nothing else
# is written: every other live request is refused (400, 401 or 403).
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="${AUTH_BASE_URL:-http://localhost:8080}"
CATALOG_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
SUBSCRIPTION_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"

AUTH_SRC="auth-service/src/main/java/com/gameflix/auth"
CATALOG_SRC="catalog-service/src/main/java/com/gameflix/catalog"
SUBSCRIPTION_SRC="subscription-service/src/main/java/com/gameflix/subscription"
WEB_SRC="web-frontend/src/main/java/com/gameflix/web"
TEMPLATES="web-frontend/src/main/resources/templates"
MIGRATION="auth-service/src/main/resources/db/migration/V10__account_deletion.sql"
AUTH_PROPERTIES="auth-service/src/main/resources/application.properties"
ADR="docs/adr/ADR-008-service-tokens.md"
TIME_TRAVEL="scripts/demo-time-travel.sh"
FLOW_CHECK="scripts/flow-check.sh"
LIMITATIONS="docs/KNOWN_LIMITATIONS.md"
WALKTHROUGH="docs/walkthroughs/account-deletion.md"
DECISION_LOG="DECISION_LOG.md"

# The fixed answer to a wrong recovery code (spec.md contract).
CODE_NOT_VALID="That recovery code is not valid"
# The throwaway user's password (not a secret: the account is a test account).
PASSWORD="correct-horse-battery"

PASSED=0
FAILED=0
SKIPPED=0

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Prints one top-level field of a JSON file, or nothing. $1 file, $2 field.
json_field() {
  python3 -I -c 'import json,sys
d=json.load(open(sys.argv[1]))
v=d.get(sys.argv[2]) if isinstance(d,dict) else None
print("" if v is None else v)' "$1" "$2" 2>/dev/null
}

# Contract (static; spec.md "Contract"): every new production file exists.
check_contract_files() {
  local file
  for file in \
    "$CATALOG_SRC/UserDataService.java" \
    "$CATALOG_SRC/InternalUserDataController.java" \
    "$SUBSCRIPTION_SRC/UserDataService.java" \
    "$SUBSCRIPTION_SRC/InternalUserDataController.java" \
    "$MIGRATION" \
    "$AUTH_SRC/AccountStatus.java" \
    "$AUTH_SRC/DeletionUnavailableException.java" \
    "$AUTH_SRC/dto/DeletionRequest.java" \
    "$AUTH_SRC/dto/DeletionResponse.java" \
    "$AUTH_SRC/dto/RecoveryRequest.java" \
    "$AUTH_SRC/AccountDeletionService.java" \
    "$AUTH_SRC/AccountDeletionJob.java" \
    "$AUTH_SRC/AccountDeletionController.java" \
    "$WEB_SRC/dto/DeletionResult.java" \
    "$WEB_SRC/AccountDeletionPageController.java"; do
    if [ -f "$file" ]; then
      pass "contract: $file exists"
    else
      fail "contract: $file exists"
    fi
  done
}

# Contract (static; spec.md V10): users gains status, deletion_requested_at and recovery_code_hash.
check_migration() {
  local column
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists with the three columns"
    return
  fi
  for column in status deletion_requested_at recovery_code_hash; do
    if grep -qi 'users' "$MIGRATION" && grep -q "$column" "$MIGRATION"; then
      pass "contract: $MIGRATION adds users.$column"
    else
      fail "contract: $MIGRATION adds users.$column"
    fi
  done
}

# Contract (static; spec.md "docs/adr/ADR-008-service-tokens.md"): the ADR records D-71.
check_adr() {
  if [ -f "$ADR" ] && grep -q 'D-71' "$ADR"; then
    pass "contract: $ADR exists and records D-71"
  else
    fail "contract: $ADR exists and records D-71"
  fi
}

# Contract (static; spec.md AccountDeletionController): recovery is public.
check_security_config() {
  if grep -q '/api/v1/account-recovery' "$AUTH_SRC/SecurityConfig.java"; then
    pass "contract: Auth SecurityConfig permits /api/v1/account-recovery"
  else
    fail "contract: Auth SecurityConfig permits /api/v1/account-recovery"
  fi
}

# Contract (static; spec.md AccountDeletionJob): the recovery window property is 14 days.
check_configuration() {
  if grep -Eq '^gameflix\.deletion\.recovery-days[[:space:]]*=[[:space:]]*14[[:space:]]*$' "$AUTH_PROPERTIES"; then
    pass "contract: $AUTH_PROPERTIES has gameflix.deletion.recovery-days=14"
  else
    fail "contract: $AUTH_PROPERTIES has gameflix.deletion.recovery-days=14"
  fi
}

# Contract (static; spec.md "Templates"): the three pages exist with <main> and no <script>;
# account.html links to /account/delete; login.html links to /account/recover.
check_templates() {
  local file
  for file in "$TEMPLATES/account-delete.html" "$TEMPLATES/account-deleted.html" "$TEMPLATES/account-recover.html"; do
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
  if grep -q '/account/delete' "$TEMPLATES/account.html"; then
    pass "contract: account.html links to /account/delete"
  else
    fail "contract: account.html links to /account/delete"
  fi
  if grep -q '/account/recover' "$TEMPLATES/login.html"; then
    pass "contract: login.html links to /account/recover"
  else
    fail "contract: login.html links to /account/recover"
  fi
}

# Scripts (static; spec.md "Scripts and records"): the time-travel action and the flow-check steps.
check_scripts() {
  if grep -q 'deletion-due' "$TIME_TRAVEL"; then
    pass "scripts: $TIME_TRAVEL has the deletion-due action"
  else
    fail "scripts: $TIME_TRAVEL has the deletion-due action"
  fi
  if grep -q '/account/delete' "$FLOW_CHECK" && grep -q '/account/recover' "$FLOW_CHECK"; then
    pass "AC-6: $FLOW_CHECK has the /account/delete and /account/recover steps"
  else
    fail "AC-6: $FLOW_CHECK has the /account/delete and /account/recover steps"
  fi
}

# Records (static; idea.md "Constraints"): the 15-minute access token after deletion is recorded.
check_limitations() {
  # The line must be about deleting the account (not the older profile-deletion rows).
  if grep -Ei 'account deletion|deleted account|deleting (an|the|their|your) account|PENDING_DELETION|run 24' "$LIMITATIONS" \
      | grep -Eqi '15[- ]minute|15 min'; then
    pass "records: $LIMITATIONS mentions the 15-minute access token after deletion"
  else
    fail "records: $LIMITATIONS mentions the 15-minute access token after deletion"
  fi
}

# Records (static; docs/conventions.md): the walkthrough exists and a decision row names run 24.
check_records() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
  # A new row (after D-104, the last one of run 23) that names run 24; older rows that only
  # mention run 24 in passing do not count.
  if grep -Ei '^\| D-[0-9]+ .*(run 24|24-account-deletion)' "$DECISION_LOG" \
      | awk -F'D-' '{ split($2, parts, " "); if (parts[1] + 0 > 104) found = 1 } END { exit found ? 0 : 1 }'; then
    pass "records: $DECISION_LOG has a new row for run 24"
  else
    fail "records: $DECISION_LOG has a new row for run 24"
  fi
}

# Live: sends one request and checks the status code.
# $1 description, $2 expected status, $3 method, $4 URL, $5 bearer token (may be empty).
check_live_status() {
  local description="$1" expected="$2" method="$3" url="$4" token="${5:-}" status
  if [ -n "$token" ]; then
    status="$(curl -s --max-time 20 -o /dev/null -X "$method" -H "Authorization: Bearer $token" \
      -w '%{http_code}' "$url")"
  else
    status="$(curl -s --max-time 20 -o /dev/null -X "$method" -w '%{http_code}' "$url")"
  fi
  case "$status" in
    000) skip "live: $url not reachable (start the stack)" ;;
    "$expected") pass "live: $description is $expected" ;;
    *) fail "live: $description is $expected (got $status)" ;;
  esac
}

# Live (AC-4; D-71): a freshly registered USER gets 403 on both internal delete paths.
check_live_user_token() {
  local suffix name status access url
  suffix="$(date +%s)$RANDOM"
  name="del24$suffix"
  status="$(curl -s --max-time 10 -o "$TMP_DIR/register.json" -w '%{http_code}' -X POST \
    -H 'Content-Type: application/json' \
    -d "{\"username\":\"$name\",\"email\":\"$name@example.test\",\"password\":\"$PASSWORD\",\"region\":\"US\"}" \
    "$AUTH_URL/api/auth/register")"
  if [ "$status" = "000" ]; then
    skip "live: $AUTH_URL not reachable, USER-token checks not run (start the stack)"
    return
  fi
  if [ "$status" != "201" ]; then
    fail "live: register a throwaway user (got $status)"
    return
  fi
  status="$(curl -s --max-time 10 -o "$TMP_DIR/login.json" -w '%{http_code}' -X POST \
    -H 'Content-Type: application/json' \
    -d "{\"email\":\"$name@example.test\",\"password\":\"$PASSWORD\"}" \
    "$AUTH_URL/api/auth/login")"
  access="$(json_field "$TMP_DIR/login.json" accessToken)"
  if [ "$status" != "200" ] || [ -z "$access" ]; then
    fail "live: sign in the throwaway user (got $status)"
    return
  fi
  pass "live: register and sign in a throwaway USER"

  for url in "$CATALOG_URL/api/v1/internal/users/1/data" "$SUBSCRIPTION_URL/api/v1/internal/users/1/data"; do
    check_live_status "DELETE $url with a USER token" 403 DELETE "$url" "$access"
  done
}

# Live (AC-2; idea.md failure cases): a bogus recovery code is 400 with the fixed message.
check_live_recovery() {
  local status message
  status="$(curl -s --max-time 10 -o "$TMP_DIR/recover.json" -w '%{http_code}' -X POST \
    -H 'Content-Type: application/json' \
    -d '{"username":"no_such_user_24","recoveryCode":"AAAAA-BBBBB-CCCCC-DDDDD"}' \
    "$AUTH_URL/api/v1/account-recovery")"
  if [ "$status" = "000" ]; then
    skip "live: $AUTH_URL not reachable (start the stack)"
    return
  fi
  message="$(json_field "$TMP_DIR/recover.json" message)"
  if [ "$status" = "400" ] && [ "$message" = "$CODE_NOT_VALID" ]; then
    pass "live: POST /api/v1/account-recovery with a bogus code is 400 \"$CODE_NOT_VALID\""
  else
    fail "live: POST /api/v1/account-recovery with a bogus code is 400 \"$CODE_NOT_VALID\" (got $status \"$message\")"
  fi
}

check_contract_files
check_migration
check_adr
check_security_config
check_configuration
check_templates
check_scripts
check_limitations
check_records
check_live_user_token
# AC-4 (spec contract: none → 401): the internal deletes need a token.
check_live_status "DELETE /api/v1/internal/users/1/data without a token on Catalog" 401 DELETE \
  "$CATALOG_URL/api/v1/internal/users/1/data"
check_live_status "DELETE /api/v1/internal/users/1/data without a token on Subscription" 401 DELETE \
  "$SUBSCRIPTION_URL/api/v1/internal/users/1/data"
check_live_recovery

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
