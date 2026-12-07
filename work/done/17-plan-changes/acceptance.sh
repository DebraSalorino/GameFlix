#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 17-plan-changes that the JUnit tests cannot
# make (spec.md contract): the V5 migration (one pending change per
# subscription: subscription_id is both primary key and foreign key), the
# upgrade template, the plans page buttons, the walkthrough; and a live
# check that the quote endpoint refuses a request without a token.
# AC-1 to AC-4 are SubscriptionServiceTest and
# SubscriptionPlanChangeControllerTest; AC-5 is PlanChangePagesTest and
# PlansPageWebTest; AC-6 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/17-plan-changes/acceptance.sh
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
MIGRATION="subscription-service/src/main/resources/db/migration/V5__pending_plan_change.sql"
UPGRADE_TEMPLATE="web-frontend/src/main/resources/templates/upgrade.html"
PLANS_TEMPLATE="web-frontend/src/main/resources/templates/plans.html"
WALKTHROUGH="docs/walkthroughs/plan-changes.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static; idea.md Constraints, SPEC-R2 7.1): V5__pending_plan_change.sql creates table
# `pending_plan_change` with PRIMARY KEY (`subscription_id`) and a FOREIGN KEY on subscription_id,
# so a subscription can hold at most one pending change.
check_migration() {
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists"
    return
  fi
  pass "contract: $MIGRATION exists"
  if grep -q 'CREATE TABLE `pending_plan_change`' "$MIGRATION"; then
    pass "contract: V5 creates table \`pending_plan_change\`"
  else
    fail "contract: V5 creates table \`pending_plan_change\`"
  fi
  if grep -q 'PRIMARY KEY (`subscription_id`)' "$MIGRATION"; then
    pass "contract: V5 has PRIMARY KEY (\`subscription_id\`)"
  else
    fail "contract: V5 has PRIMARY KEY (\`subscription_id\`)"
  fi
  if grep -Eq 'FOREIGN KEY \(`?subscription_id`?\)' "$MIGRATION"; then
    pass "contract: V5 has a FOREIGN KEY on subscription_id"
  else
    fail "contract: V5 has a FOREIGN KEY on subscription_id"
  fi
}

# AC-1/AC-2 (static; contract upgrade.html): templates/upgrade.html exists, has a <main landmark
# and no JavaScript.
check_upgrade_template() {
  if [ ! -f "$UPGRADE_TEMPLATE" ]; then
    fail "AC-2: $UPGRADE_TEMPLATE exists"
    return
  fi
  pass "AC-2: $UPGRADE_TEMPLATE exists"
  if grep -q '<main' "$UPGRADE_TEMPLATE"; then
    pass "AC-2: upgrade.html has a <main> landmark"
  else
    fail "AC-2: upgrade.html has a <main> landmark"
  fi
  if grep -qi '<script' "$UPGRADE_TEMPLATE"; then
    fail "AC-2: upgrade.html has no <script>"
  else
    pass "AC-2: upgrade.html has no <script>"
  fi
}

# AC-5 (static; contract plans.html): the plans page has the "Switch at renewal" and
# "Keep my current plan" buttons.
check_plans_template() {
  local text
  for text in "Switch at renewal" "Keep my current plan"; do
    if grep -q "$text" "$PLANS_TEMPLATE" 2>/dev/null; then
      pass "AC-5: plans.html contains \"$text\""
    else
      fail "AC-5: plans.html contains \"$text\""
    fi
  done
}

# Records (static): the walkthrough of one plan change exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-1 (live; SECURITY): GET /api/v1/subscriptions/current/upgrade-quote?planId=3 without a token
# is 401. SKIP when the Subscription Service is not reachable.
check_live_quote_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' \
    "$SUBSCRIPTION_BASE_URL/api/v1/subscriptions/current/upgrade-quote?planId=3")"
  if [ "$status" = "000" ]; then
    skip "live AC-1: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-1: GET /api/v1/subscriptions/current/upgrade-quote?planId=3 without a token is 401"
  else
    fail "live AC-1: GET /api/v1/subscriptions/current/upgrade-quote?planId=3 without a token is 401 (got $status)"
  fi
}

check_migration
check_upgrade_template
check_plans_template
check_walkthrough
check_live_quote_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
