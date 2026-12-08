#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 22-audit-viewer that the JUnit tests
# cannot make (spec.md contract): the contract files exist, the audit
# template has a <main> landmark and no JavaScript, /admin links to the
# audit page, each of the three clients has adminAudit, the flow check
# has the audit step, the walkthrough and the decision row exist; and
# live checks that the web page /admin/audit is the 404 page for a USER
# and sends a visitor without a cookie to /login.
# AC-1 to AC-5 are AuditLogMergerTest and AdminAuditPagesWebTest;
# AC-6 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/22-audit-viewer/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it);
# WEB_BASE_URL overrides the default URL.
# A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live checks register one throwaway user through the web form
# (unique name); nothing else is written. No administrator password is
# needed. SECURITY: the cookie jar holds a token; it stays in a temp
# directory that is deleted on exit and is never printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

WEB_URL="${WEB_BASE_URL:-http://localhost:8081}"
PASSWORD="correct-horse-battery"

WEB_SRC="web-frontend/src/main/java/com/gameflix/web"
TEMPLATES="web-frontend/src/main/resources/templates/admin"
FLOW_CHECK="scripts/flow-check.sh"
WALKTHROUGH="docs/walkthroughs/audit-viewer.md"
DECISION_LOG="DECISION_LOG.md"

PASSED=0
FAILED=0
SKIPPED=0

# Temp directory for the cookie jar (it holds a token); removed whatever happens.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
JAR="$TMP_DIR/cookies.txt"

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Sends a request as a browser would, with the cookie jar, and prints only
# "status -> redirect target". Extra curl arguments come after.
status_of() {
  curl -s --max-time 20 -o /dev/null -H 'Accept: text/html' -b "$JAR" -c "$JAR" \
    -w '%{http_code} -> %{redirect_url}' "$@"
}

# Contract (static; spec.md "Contract"): every new production file exists.
check_contract_files() {
  local file
  for file in \
    "$WEB_SRC/dto/AuditEntry.java" \
    "$WEB_SRC/dto/AuditPage.java" \
    "$WEB_SRC/dto/AuditRow.java" \
    "$WEB_SRC/AuditLogMerger.java" \
    "$WEB_SRC/AdminAuditPageController.java"; do
    if [ -f "$file" ]; then
      pass "contract: $file exists"
    else
      fail "contract: $file exists"
    fi
  done
}

# Contract (static; spec.md "Template"; SPEC-R2 8.3): admin/audit.html exists with a <main
# landmark and no <script tag; admin/index.html links to /admin/audit.
check_template() {
  local file="$TEMPLATES/audit.html"
  if [ ! -f "$file" ]; then
    fail "contract: $file exists"
  else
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
  fi
  if grep -q '/admin/audit' "$TEMPLATES/index.html" 2>/dev/null; then
    pass "contract: $TEMPLATES/index.html links to /admin/audit"
  else
    fail "contract: $TEMPLATES/index.html links to /admin/audit"
  fi
}

# Contract (static; spec.md "Contract"): each client has adminAudit calling the services' audit path.
check_clients() {
  local client file
  for client in AuthClient CatalogClient SubscriptionClient; do
    file="$WEB_SRC/$client.java"
    if grep -q 'AuditPage adminAudit(String token, int page)' "$file" 2>/dev/null \
        && grep -q '/api/v1/admin/audit' "$file"; then
      pass "contract: $client has adminAudit for /api/v1/admin/audit"
    else
      fail "contract: $client has adminAudit for /api/v1/admin/audit"
    fi
  done
}

# AC-6 (static; idea.md "Done when" 5): flow-check.sh reads /admin/audit and looks for OVERRIDE_CREATED.
check_flow_check() {
  if grep -q '/admin/audit' "$FLOW_CHECK" && grep -q 'OVERRIDE_CREATED' "$FLOW_CHECK"; then
    pass "AC-6: $FLOW_CHECK has the /admin/audit step with OVERRIDE_CREATED"
  else
    fail "AC-6: $FLOW_CHECK has the /admin/audit step with OVERRIDE_CREATED"
  fi
}

# Records (static; docs/conventions.md): the walkthrough exists and a decision row names run 22.
check_records() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
  # A new row (after D-102, the last one of run 21) that names run 22; older rows that only
  # mention run 22 in passing do not count.
  if grep -Ei '^\| D-[0-9]+ .*(run 22|22-audit-viewer)' "$DECISION_LOG" \
      | awk -F'D-' '{ split($2, parts, " "); if (parts[1] + 0 > 102) found = 1 } END { exit found ? 0 : 1 }'; then
    pass "records: $DECISION_LOG has a new row for run 22"
  else
    fail "records: $DECISION_LOG has a new row for run 22"
  fi
}

# Live (AdminInterceptor; SPEC-R2 8.3): without a cookie, /admin/audit redirects to /login.
check_live_no_cookie() {
  local result
  result="$(curl -s --max-time 20 -o /dev/null -H 'Accept: text/html' \
    -w '%{http_code} -> %{redirect_url}' "$WEB_URL/admin/audit")"
  case "$result" in
    000*) skip "live: $WEB_URL not reachable (start the stack)" ;;
    302*/login) pass "live: GET /admin/audit without a cookie redirects to /login" ;;
    *) fail "live: GET /admin/audit without a cookie redirects to /login (got $result)" ;;
  esac
}

# Live (AC-5; SPEC-R2 8.3): a freshly registered USER, signed in through the web form, gets 404.
check_live_user() {
  local suffix name email result status
  suffix="$(date +%s)$RANDOM"
  name="aud22$suffix"
  email="$name@example.test"
  result="$(status_of --data-urlencode "username=$name" --data-urlencode "email=$email" \
    -d "password=$PASSWORD&region=US" "$WEB_URL/register")"
  case "$result" in
    000*)
      skip "live: $WEB_URL not reachable, USER check not run (start the stack)"
      return ;;
    429*)
      skip "live: registration rate limit reached for this address, USER check not run"
      return ;;
    302*"/login?registered") ;;
    *)
      fail "live: register a throwaway user through the web form (got $result)"
      return ;;
  esac
  result="$(status_of --data-urlencode "email=$email" -d "password=$PASSWORD" "$WEB_URL/login")"
  case "$result" in
    302*) ;;
    *)
      fail "live: sign in the throwaway user through the web form (got $result)"
      return ;;
  esac
  if ! grep -q 'gf_token' "$JAR"; then
    fail "live: sign in the throwaway user sets the gf_token cookie"
    return
  fi
  pass "live: register and sign in a throwaway USER through the web form"

  status="$(curl -s --max-time 20 -o "$TMP_DIR/audit.html" -H 'Accept: text/html' -b "$JAR" -c "$JAR" \
    -w '%{http_code}' "$WEB_URL/admin/audit")"
  if [ "$status" = "404" ] && grep -q 'We could not find that page.' "$TMP_DIR/audit.html"; then
    pass "live: GET /admin/audit as a USER is the 404 page"
  else
    fail "live: GET /admin/audit as a USER is the 404 page (got $status)"
  fi
}

check_contract_files
check_template
check_clients
check_flow_check
check_records
check_live_no_cookie
check_live_user

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
