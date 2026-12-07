#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 15-subscription-states that the JUnit tests
# cannot make (spec.md contract: the V3 migration, the six statuses, the
# cancel-confirm and account templates, the walkthrough; live checks that
# the two new endpoints refuse a request without a token). AC-1 is
# EntitlementServiceTest; AC-2 to AC-4 are SubscriptionServiceTest,
# EntitlementServiceTest and SubscriptionStatesControllerTest; AC-5 is
# AccountCancelPagesTest and AccountCancelWebTest; AC-6 is flow-check.sh
# plus scripts/verify.sh.
#
#   work/active/15-subscription-states/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is changed and .env is never read: the live checks send no token,
# so the service refuses them before doing anything.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

SUBSCRIPTION_BASE_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
MIGRATION="subscription-service/src/main/resources/db/migration/V3__subscription_states.sql"
STATUS_ENUM="subscription-service/src/main/java/com/gameflix/subscription/SubscriptionStatus.java"
TEMPLATES="web-frontend/src/main/resources/templates"
WALKTHROUGH="docs/walkthroughs/subscription-states.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static): V3__subscription_states.sql adds canceled_at, grace_started_at and
# payment_method_status to `subscription` and creates table `invoice`. Spaces and letter case
# are ignored; the backticks around `invoice` are optional.
check_migration() {
  local flat column
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists"
    return
  fi
  pass "contract: $MIGRATION exists"
  # One line, no spaces, upper case, so formatting does not matter.
  flat="$(tr -d ' \t\r\n' < "$MIGRATION" | tr '[:lower:]' '[:upper:]')"
  for column in CANCELED_AT GRACE_STARTED_AT PAYMENT_METHOD_STATUS; do
    if echo "$flat" | grep -q "$column"; then
      pass "contract: V3 adds column $(echo "$column" | tr '[:upper:]' '[:lower:]')"
    else
      fail "contract: V3 adds column $(echo "$column" | tr '[:upper:]' '[:lower:]')"
    fi
  done
  if echo "$flat" | grep -Eq 'CREATETABLE(IFNOTEXISTS)?`?INVOICE`?\('; then
    pass "contract: V3 creates table \`invoice\`"
  else
    fail "contract: V3 creates table \`invoice\`"
  fi
}

# Contract (static, rule E-4): SubscriptionStatus.java lists the six statuses.
check_statuses() {
  local status
  if [ ! -f "$STATUS_ENUM" ]; then
    fail "contract: $STATUS_ENUM exists"
    return
  fi
  for status in PENDING ACTIVE GRACE PAST_DUE CANCELED EXPIRED; do
    # The constant as a whole word followed by "," or ";" or the end of the line (enum list).
    if grep -Eq "^[[:space:]]*${status}[[:space:]]*(,|;|$)" "$STATUS_ENUM"; then
      pass "contract: SubscriptionStatus has $status"
    else
      fail "contract: SubscriptionStatus has $status"
    fi
  done
}

# AC-5 (static): templates/cancel-confirm.html exists, has a <main landmark and no JavaScript.
check_cancel_template() {
  local file="$TEMPLATES/cancel-confirm.html"
  if [ ! -f "$file" ]; then
    fail "AC-5: $file exists"
    return
  fi
  pass "AC-5: $file exists"
  if grep -q '<main' "$file"; then
    pass "AC-5: cancel-confirm.html has a <main> landmark"
  else
    fail "AC-5: cancel-confirm.html has a <main> landmark"
  fi
  if grep -qi '<script' "$file"; then
    fail "AC-5: cancel-confirm.html has no <script>"
  else
    pass "AC-5: cancel-confirm.html has no <script>"
  fi
}

# AC-5 (static): account.html has the "Billing history" section.
check_account_template() {
  if grep -q 'Billing history' "$TEMPLATES/account.html" 2>/dev/null; then
    pass "AC-5: account.html contains \"Billing history\""
  else
    fail "AC-5: account.html contains \"Billing history\""
  fi
}

# Records (static): the walkthrough of one cancellation request exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-4 (live): POST /api/v1/subscriptions/current/cancel without a token is refused with 401.
check_live_cancel_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' -X POST \
    "$SUBSCRIPTION_BASE_URL/api/v1/subscriptions/current/cancel")"
  if [ "$status" = "000" ]; then
    skip "live AC-4: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-4: POST /api/v1/subscriptions/current/cancel without a token is 401"
  else
    fail "live AC-4: POST /api/v1/subscriptions/current/cancel without a token is 401 (got $status)"
  fi
}

# AC-2 (live): GET /api/v1/subscriptions/invoices without a token is refused with 401.
check_live_invoices_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' \
    "$SUBSCRIPTION_BASE_URL/api/v1/subscriptions/invoices")"
  if [ "$status" = "000" ]; then
    skip "live AC-2: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-2: GET /api/v1/subscriptions/invoices without a token is 401"
  else
    fail "live AC-2: GET /api/v1/subscriptions/invoices without a token is 401 (got $status)"
  fi
}

check_migration
check_statuses
check_cancel_template
check_account_template
check_walkthrough
check_live_cancel_no_token
check_live_invoices_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
