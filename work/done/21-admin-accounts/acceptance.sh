#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 21-admin-accounts that the JUnit tests
# cannot make (spec.md contract): the contract files exist, the account
# templates have a <main> landmark and no JavaScript, /admin links to
# the accounts page, Auth's SecurityConfig restricts /api/v1/admin/**,
# the Subscription controller carries the fixed 405 message, the flow
# check has the override step, the walkthrough and the decision row
# exist; and live checks that both services refuse the new admin paths
# to a USER token (403) and to no token (401) (rule E-7).
# AC-1 is AdminAccountServiceTest and AdminAccountControllerSecurityTest;
# AC-2 is AdminSubscriptionServiceTest; AC-3 is the two
# *ControllerSecurityTest classes; AC-4 is AdminAccountPagesWebTest;
# AC-5 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/21-admin-accounts/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it);
# AUTH_BASE_URL and SUBSCRIPTION_BASE_URL override the default URLs.
# A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live checks register one throwaway user (unique name); nothing else
# is written. No administrator password is needed. SECURITY: tokens and
# .env values are never printed; response bodies that hold tokens stay in
# temp files that are deleted on exit.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="${AUTH_BASE_URL:-http://localhost:8080}"
SUBSCRIPTION_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
PASSWORD="correct-horse-battery"

AUTH_SRC="auth-service/src/main/java/com/gameflix/auth"
SUB_SRC="subscription-service/src/main/java/com/gameflix/subscription"
WEB_SRC="web-frontend/src/main/java/com/gameflix/web"
TEMPLATES="web-frontend/src/main/resources/templates/admin"
AUTH_SECURITY="$AUTH_SRC/SecurityConfig.java"
SUB_CONTROLLER="$SUB_SRC/AdminSubscriptionController.java"
FLOW_CHECK="scripts/flow-check.sh"
WALKTHROUGH="docs/walkthroughs/admin-accounts.md"
DECISION_LOG="DECISION_LOG.md"

PASSED=0
FAILED=0
SKIPPED=0

# Temp files for bodies that hold tokens; removed whatever happens.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Prints one top-level field of a JSON file (empty if absent or null).
# $1 = file, $2 = field name.
json_field() {
  python3 -I -c 'import json,sys
d=json.load(open(sys.argv[1]))
v=d.get(sys.argv[2]) if isinstance(d,dict) else None
print("" if v is None else v)' "$1" "$2" 2>/dev/null
}

# Sends a GET and prints only the HTTP status. $1 = full URL, $2 = access token or "" for none.
get_status() {
  local args=(-s --max-time 10 -o /dev/null -w '%{http_code}')
  if [ -n "$2" ]; then
    args+=(-H "Authorization: Bearer $2")
  fi
  curl "${args[@]}" "$1"
}

# Contract (static; spec.md "Contract" tables): every new production file exists.
check_contract_files() {
  local file
  for file in \
    "$AUTH_SRC/RequestRefusedException.java" \
    "$AUTH_SRC/AdminAccountService.java" \
    "$AUTH_SRC/AdminAccountController.java" \
    "$AUTH_SRC/dto/AdminAccountResponse.java" \
    "$AUTH_SRC/dto/RegionChangeRequest.java" \
    "$SUB_SRC/AdminSubscriptionService.java" \
    "$SUB_SRC/AdminSubscriptionController.java" \
    "$SUB_SRC/dto/OverrideRequest.java" \
    "$SUB_SRC/dto/OverrideResponse.java" \
    "$SUB_SRC/dto/AdminSubscriptionView.java" \
    "$WEB_SRC/AdminAccountPageController.java" \
    "$WEB_SRC/dto/AdminAccount.java" \
    "$WEB_SRC/dto/AccountOverride.java" \
    "$WEB_SRC/dto/AdminSubscriptionView.java"; do
    if [ -f "$file" ]; then
      pass "contract: $file exists"
    else
      fail "contract: $file exists"
    fi
  done
}

# Contract (static; spec.md "Templates"; SPEC-R2 8.3): admin/accounts.html and admin/account.html
# exist, each with a <main landmark and no <script tag; admin/index.html links to /admin/accounts.
check_templates() {
  local name file
  for name in accounts account; do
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
  if grep -q '/admin/accounts' "$TEMPLATES/index.html" 2>/dev/null; then
    pass "contract: $TEMPLATES/index.html links to /admin/accounts"
  else
    fail "contract: $TEMPLATES/index.html links to /admin/accounts"
  fi
}

# AC-3 (static; rule E-7; idea.md "Behavior"): Auth's SecurityConfig restricts /api/v1/admin/** to ADMIN.
check_auth_security() {
  if grep -q 'requestMatchers("/api/v1/admin/\*\*").hasRole("ADMIN")' "$AUTH_SECURITY" 2>/dev/null; then
    pass "AC-3: $AUTH_SECURITY restricts /api/v1/admin/** to ADMIN"
  else
    fail "AC-3: $AUTH_SECURITY restricts /api/v1/admin/** to ADMIN"
  fi
}

# AC-3 (static; REQ-ADM-023): AdminSubscriptionController answers PUT with the fixed message.
check_put_message() {
  if grep -q 'Subscriptions cannot be edited. No price, payment outcome or billing date can be changed.' \
      "$SUB_CONTROLLER" 2>/dev/null; then
    pass "AC-3: $SUB_CONTROLLER has the 405 message"
  else
    fail "AC-3: $SUB_CONTROLLER has the 405 message"
  fi
}

# AC-5 (static; idea.md "Done when" 6): flow-check.sh has the administrator override step.
check_flow_check() {
  if grep -q 'admin/accounts' "$FLOW_CHECK" && grep -q 'overrides' "$FLOW_CHECK"; then
    pass "AC-5: $FLOW_CHECK has the admin/accounts override step"
  else
    fail "AC-5: $FLOW_CHECK has the admin/accounts override step"
  fi
}

# Records (static; docs/conventions.md): the walkthrough exists and a decision row names run 21.
check_records() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
  # A new row (after D-101, the last one of run 20) that names run 21; older rows that only
  # mention run 21 in passing do not count.
  if grep -Ei '^\| D-[0-9]+ .*(run 21|21-admin-accounts)' "$DECISION_LOG" \
      | awk -F'D-' '{ split($2, parts, " "); if (parts[1] + 0 > 101) found = 1 } END { exit found ? 0 : 1 }'; then
    pass "records: $DECISION_LOG has a new row for run 21"
  else
    fail "records: $DECISION_LOG has a new row for run 21"
  fi
}

# Live (AC-3; rule E-7): without a token, both new admin paths are 401.
check_live_no_token() {
  local url status
  for url in "$AUTH_URL/api/v1/admin/accounts?query=ab" "$SUBSCRIPTION_URL/api/v1/admin/overrides?userId=1"; do
    status="$(get_status "$url" "")"
    if [ "$status" = "000" ]; then
      skip "live: $url not reachable (start the stack)"
    elif [ "$status" = "401" ]; then
      pass "live: GET $url without a token is 401"
    else
      fail "live: GET $url without a token is 401 (got $status)"
    fi
  done
}

# Live (AC-3; rule E-7): a freshly registered USER gets 403 on both new admin paths.
check_live_user_token() {
  local suffix name status access url
  suffix="$(date +%s)$RANDOM"
  name="adm21$suffix"
  status="$(curl -s --max-time 10 -o "$TMP_DIR/register.json" -w '%{http_code}' -X POST \
    -H 'Content-Type: application/json' \
    -d "{\"username\":\"$name\",\"email\":\"$name@example.test\",\"password\":\"$PASSWORD\",\"region\":\"US\"}" \
    "$AUTH_URL/api/auth/register")"
  if [ "$status" = "000" ]; then
    skip "live: $AUTH_URL not reachable, USER-token checks not run (start the stack)"
    skip "live: USER token on the Subscription admin path not checked"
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

  for url in "$AUTH_URL/api/v1/admin/accounts?query=ab" "$SUBSCRIPTION_URL/api/v1/admin/overrides?userId=1"; do
    status="$(get_status "$url" "$access")"
    if [ "$status" = "000" ]; then
      skip "live: $url not reachable (start the stack)"
    elif [ "$status" = "403" ]; then
      pass "live: GET $url with a USER token is 403"
    else
      fail "live: GET $url with a USER token is 403 (got $status)"
    fi
  done
}

check_contract_files
check_templates
check_auth_security
check_put_message
check_flow_check
check_records
check_live_no_token
check_live_user_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
