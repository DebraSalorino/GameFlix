#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 23-data-export that the JUnit tests cannot
# make (spec.md contract): the contract files exist, the V9 migration
# creates data_export with token_hash, Auth's SecurityConfig permits
# /api/v1/exports, Auth has the gameflix.subscription.base-url property
# and Compose gives auth-service SUBSCRIPTION_BASE_URL, the two new
# templates have a <main> landmark and no JavaScript, the flow check has
# the /account/export step, the walkthrough and the decision row exist;
# and live checks that an unknown download link is 410 and that the
# export endpoints need a token.
# AC-1 to AC-5 are the JUnit tests (CatalogExport*, SubscriptionExport*,
# DataExport*, SubscriptionClientTest, CatalogClientExportTest,
# DataExportPagesWebTest); AC-6 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/23-data-export/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it);
# AUTH_BASE_URL, CATALOG_BASE_URL and SUBSCRIPTION_BASE_URL override the
# default URLs. A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written: every live request is refused (401 or 410).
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
MIGRATION="auth-service/src/main/resources/db/migration/V9__data_export.sql"
AUTH_PROPERTIES="auth-service/src/main/resources/application.properties"
COMPOSE="compose.yaml"
FLOW_CHECK="scripts/flow-check.sh"
WALKTHROUGH="docs/walkthroughs/data-export.md"
DECISION_LOG="DECISION_LOG.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static; spec.md "Contract"): every new production file exists.
check_contract_files() {
  local file
  for file in \
    "$CATALOG_SRC/dto/ExportFavorite.java" \
    "$CATALOG_SRC/dto/ExportPlay.java" \
    "$CATALOG_SRC/dto/CatalogExportResponse.java" \
    "$CATALOG_SRC/CatalogExportService.java" \
    "$CATALOG_SRC/CatalogExportController.java" \
    "$SUBSCRIPTION_SRC/dto/ExportSubscription.java" \
    "$SUBSCRIPTION_SRC/dto/ExportSession.java" \
    "$SUBSCRIPTION_SRC/dto/SubscriptionExportResponse.java" \
    "$SUBSCRIPTION_SRC/SubscriptionExportService.java" \
    "$SUBSCRIPTION_SRC/SubscriptionExportController.java" \
    "$MIGRATION" \
    "$AUTH_SRC/DataExport.java" \
    "$AUTH_SRC/DataExportRepository.java" \
    "$AUTH_SRC/ExportUnavailableException.java" \
    "$AUTH_SRC/SubscriptionClient.java" \
    "$AUTH_SRC/dto/ExportCreatedResponse.java" \
    "$AUTH_SRC/DataExportService.java" \
    "$AUTH_SRC/DataExportController.java" \
    "$WEB_SRC/dto/ExportLink.java" \
    "$WEB_SRC/DataExportPageController.java"; do
    if [ -f "$file" ]; then
      pass "contract: $file exists"
    else
      fail "contract: $file exists"
    fi
  done
}

# Contract (static; spec.md V9): the migration creates table data_export with a token_hash column.
check_migration() {
  if grep -qi 'create table.*data_export' "$MIGRATION" 2>/dev/null && grep -q 'token_hash' "$MIGRATION"; then
    pass "contract: $MIGRATION creates data_export with token_hash"
  else
    fail "contract: $MIGRATION creates data_export with token_hash"
  fi
}

# Contract (static; spec.md DataExportController): SecurityConfig permits the public download path.
check_security_config() {
  if grep -q '/api/v1/exports' "$AUTH_SRC/SecurityConfig.java"; then
    pass "contract: Auth SecurityConfig permits /api/v1/exports"
  else
    fail "contract: Auth SecurityConfig permits /api/v1/exports"
  fi
}

# Contract (static; spec.md SubscriptionClient): the property and the Compose variable exist.
check_configuration() {
  if grep -q '^gameflix.subscription.base-url' "$AUTH_PROPERTIES"; then
    pass "contract: $AUTH_PROPERTIES has gameflix.subscription.base-url"
  else
    fail "contract: $AUTH_PROPERTIES has gameflix.subscription.base-url"
  fi
  # Only the auth-service block of compose.yaml: from "  auth-service:" to the next service.
  if awk '/^  auth-service:/ { inside = 1; next } /^  [a-z]/ { inside = 0 } inside' "$COMPOSE" \
      | grep -q 'SUBSCRIPTION_BASE_URL'; then
    pass "contract: $COMPOSE gives auth-service SUBSCRIPTION_BASE_URL"
  else
    fail "contract: $COMPOSE gives auth-service SUBSCRIPTION_BASE_URL"
  fi
}

# Contract (static; spec.md "Templates"): the two new pages exist with a <main> landmark and no
# <script>; account.html posts to /account/export with "Download my data".
check_templates() {
  local file
  for file in "$TEMPLATES/account-export.html" "$TEMPLATES/export-gone.html"; do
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
  if grep -q '/account/export' "$TEMPLATES/account.html" && grep -q 'Download my data' "$TEMPLATES/account.html"; then
    pass "contract: account.html has the Download my data form to /account/export"
  else
    fail "contract: account.html has the Download my data form to /account/export"
  fi
}

# AC-6 (static; idea.md "Done when" 6): flow-check.sh requests an export through the page.
check_flow_check() {
  if grep -q '/account/export' "$FLOW_CHECK"; then
    pass "AC-6: $FLOW_CHECK has the /account/export step"
  else
    fail "AC-6: $FLOW_CHECK has the /account/export step"
  fi
}

# Records (static; docs/conventions.md): the walkthrough exists and a decision row names run 23.
check_records() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
  # A new row (after D-103, the last one of run 22) that names run 23; older rows that only
  # mention run 23 in passing do not count.
  if grep -Ei '^\| D-[0-9]+ .*(run 23|23-data-export)' "$DECISION_LOG" \
      | awk -F'D-' '{ split($2, parts, " "); if (parts[1] + 0 > 103) found = 1 } END { exit found ? 0 : 1 }'; then
    pass "records: $DECISION_LOG has a new row for run 23"
  else
    fail "records: $DECISION_LOG has a new row for run 23"
  fi
}

# Live: sends one request with no token and checks the status code.
# $1 description, $2 expected status, $3 method, $4 URL.
check_live_status() {
  local description="$1" expected="$2" method="$3" url="$4" status
  status="$(curl -s --max-time 20 -o /dev/null -X "$method" -w '%{http_code}' "$url")"
  case "$status" in
    000) skip "live: $url not reachable (start the stack)" ;;
    "$expected") pass "live: $description is $expected" ;;
    *) fail "live: $description is $expected (got $status)" ;;
  esac
}

check_contract_files
check_migration
check_security_config
check_configuration
check_templates
check_flow_check
check_records
# AC-4 (idea.md failure cases): an unknown token is 410, with no sign-in.
check_live_status "GET /api/v1/exports/not-a-real-token on Auth" 410 GET "$AUTH_URL/api/v1/exports/not-a-real-token"
# Spec contract: requesting an export needs the user's token.
check_live_status "POST /api/v1/users/me/exports without a token on Auth" 401 POST "$AUTH_URL/api/v1/users/me/exports"
# AC-1 (spec contract: none → 401): the services' export endpoints need a token.
check_live_status "GET /api/v1/me/export without a token on Catalog" 401 GET "$CATALOG_URL/api/v1/me/export"
check_live_status "GET /api/v1/me/export without a token on Subscription" 401 GET "$SUBSCRIPTION_URL/api/v1/me/export"

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
