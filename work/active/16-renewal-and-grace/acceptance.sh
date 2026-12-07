#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 16-renewal-and-grace that the JUnit tests
# cannot make (spec.md contract and "Demo script"): the demo script, its
# README mention and its refusals, ADR-007, the job class, the interval
# setting, the payment template, the walkthrough; and a live check that
# the new payment-method endpoint refuses a request without a token.
# AC-1 to AC-3 are SubscriptionServiceTest, LifecycleJobTest and
# SubscriptionRenewalControllerTest; AC-4 is GraceBannerWebTest; AC-5 is
# AccountPaymentPagesTest and AccountPaymentWebTest; the rest of AC-6 is
# flow-check.sh plus scripts/verify.sh.
#
#   work/active/16-renewal-and-grace/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A check whose service or tool is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# .env is never read or printed. The refusal checks run the demo script
# only in ways it must refuse (a Compose project that is not this one, a
# username with a quote), so it changes nothing.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

SUBSCRIPTION_BASE_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
DEMO_SCRIPT="scripts/demo-time-travel.sh"
JOB="subscription-service/src/main/java/com/gameflix/subscription/LifecycleJob.java"
PROPERTIES="subscription-service/src/main/resources/application.properties"
PAYMENT_TEMPLATE="web-frontend/src/main/resources/templates/payment.html"
WALKTHROUGH="docs/walkthroughs/renewal-and-grace.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Demo script (static): scripts/demo-time-travel.sh exists, is executable, and says within its
# first 15 lines that it is a demo tool (idea.md Constraints).
check_demo_script_static() {
  if [ ! -f "$DEMO_SCRIPT" ]; then
    fail "demo: $DEMO_SCRIPT exists"
    return
  fi
  pass "demo: $DEMO_SCRIPT exists"
  if [ -x "$DEMO_SCRIPT" ]; then
    pass "demo: $DEMO_SCRIPT is executable"
  else
    fail "demo: $DEMO_SCRIPT is executable"
  fi
  if head -n 15 "$DEMO_SCRIPT" | grep -qi 'demo tool'; then
    pass "demo: $DEMO_SCRIPT says \"demo tool\" in its first 15 lines"
  else
    fail "demo: $DEMO_SCRIPT says \"demo tool\" in its first 15 lines"
  fi
}

# Demo script (static): README.md mentions demo-time-travel (idea.md Constraints).
check_readme() {
  if grep -q 'demo-time-travel' README.md 2>/dev/null; then
    pass "demo: README.md mentions demo-time-travel"
  else
    fail "demo: README.md mentions demo-time-travel"
  fi
}

# Records (static): docs/adr/ has an ADR-007 file (scheduled jobs and simulated renewals).
check_adr() {
  if ls docs/adr/ADR-007* >/dev/null 2>&1; then
    pass "records: docs/adr/ADR-007 exists"
  else
    fail "records: docs/adr/ADR-007 exists"
  fi
}

# Contract (static): LifecycleJob.java exists and calls processDue.
check_job() {
  if [ ! -f "$JOB" ]; then
    fail "contract: $JOB exists"
    return
  fi
  pass "contract: $JOB exists"
  if grep -q 'processDue(' "$JOB"; then
    pass "contract: LifecycleJob calls processDue"
  else
    fail "contract: LifecycleJob calls processDue"
  fi
}

# Contract (static; conventions "every setting has a comment"): application.properties reads
# GAMEFLIX_JOBS_INTERVAL_SECONDS, and the line just above that setting is a comment.
check_interval_property() {
  local line_number previous
  line_number="$(grep -n 'GAMEFLIX_JOBS_INTERVAL_SECONDS' "$PROPERTIES" 2>/dev/null | head -n 1 | cut -d: -f1)"
  if [ -z "$line_number" ]; then
    fail "contract: $PROPERTIES uses GAMEFLIX_JOBS_INTERVAL_SECONDS"
    return
  fi
  pass "contract: $PROPERTIES uses GAMEFLIX_JOBS_INTERVAL_SECONDS"
  previous="$(sed -n "$((line_number - 1))p" "$PROPERTIES")"
  if echo "$previous" | grep -Eq '^[[:space:]]*#'; then
    pass "contract: the interval setting has a comment line above it"
  else
    fail "contract: the interval setting has a comment line above it"
  fi
}

# AC-5 (static): templates/payment.html exists, has a <main landmark and no JavaScript.
check_payment_template() {
  if [ ! -f "$PAYMENT_TEMPLATE" ]; then
    fail "AC-5: $PAYMENT_TEMPLATE exists"
    return
  fi
  pass "AC-5: $PAYMENT_TEMPLATE exists"
  if grep -q '<main' "$PAYMENT_TEMPLATE"; then
    pass "AC-5: payment.html has a <main> landmark"
  else
    fail "AC-5: payment.html has a <main> landmark"
  fi
  if grep -qi '<script' "$PAYMENT_TEMPLATE"; then
    fail "AC-5: payment.html has no <script>"
  else
    pass "AC-5: payment.html has no <script>"
  fi
}

# Records (static): the walkthrough of one renewal exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# AC-6 (behaviour; idea.md "Done when" 6): under a Compose project name that is not this one,
# `docker compose ps -q mysql` finds no container of this project, so the script must refuse:
# non-zero exit, and no "old -> new" change printed. SKIP when Docker is not available.
check_refuses_other_project() {
  local output code
  if [ ! -x "$DEMO_SCRIPT" ]; then
    fail "AC-6: $DEMO_SCRIPT refuses another Compose project (script missing or not executable)"
    return
  fi
  if ! docker info >/dev/null 2>&1; then
    skip "AC-6: $DEMO_SCRIPT refuses another Compose project (Docker not available)"
    return
  fi
  output="$(COMPOSE_PROJECT_NAME=gameflix-not-this-project "$DEMO_SCRIPT" someone renew-due 2>&1)"
  code=$?
  if [ "$code" -eq 0 ]; then
    fail "AC-6: $DEMO_SCRIPT refuses another Compose project (exit 0)"
  elif ! echo "$output" | grep -q "Refusing" || echo "$output" | grep -q "Before:"; then
    # (run 16 review: the script prints "Before:"/"After:" when it changes something.)
    fail "AC-6: $DEMO_SCRIPT refuses another Compose project (no refusal, or it printed a change)"
  else
    pass "AC-6: $DEMO_SCRIPT refuses another Compose project (exit $code, nothing changed)"
  fi
}

# AC-6 (behaviour; run 16 review): the real safeguard, the container's Compose working-directory
# label. Running the script through a symbolic link to this folder, with this project's name,
# finds this project's mysql container, but its label names the real folder, not the link, so the
# script must refuse with "belongs to". SKIP when Docker or this project's mysql is not running.
check_refuses_other_working_dir() {
  local link output code
  if ! docker info >/dev/null 2>&1 || [ -z "$(docker compose ps -q mysql 2>/dev/null)" ]; then
    skip "AC-6: the working-directory label check (Docker or this project's mysql not running)"
    return
  fi
  link="$(mktemp -d)/gameflix-link"
  ln -s "$PWD" "$link"
  output="$(COMPOSE_PROJECT_NAME="$(basename "$PWD")" "$link/scripts/demo-time-travel.sh" someone renew-due 2>&1)"
  code=$?
  rm -f "$link"
  if [ "$code" -ne 0 ] && echo "$output" | grep -q "belongs to"; then
    pass "AC-6: the script refuses a container whose Compose folder is not this one"
  else
    fail "AC-6: the script refuses a container whose Compose folder is not this one (exit $code)"
  fi
}

# Demo script (behaviour; spec.md "Username must match ^[A-Za-z0-9_]{3,30}$"): a username with a
# quote is refused with a non-zero exit, so it can never reach the SQL.
check_refuses_quoted_username() {
  local code
  if [ ! -x "$DEMO_SCRIPT" ]; then
    fail "demo: $DEMO_SCRIPT refuses a username with a quote (script missing or not executable)"
    return
  fi
  "$DEMO_SCRIPT" "x'y" renew-due >/dev/null 2>&1
  code=$?
  if [ "$code" -ne 0 ]; then
    pass "demo: $DEMO_SCRIPT refuses a username with a quote (exit $code)"
  else
    fail "demo: $DEMO_SCRIPT refuses a username with a quote (exit 0)"
  fi
}

# AC-3 (live): PUT /api/v1/subscriptions/current/simulated-payment-method without a token is 401.
check_live_payment_method_no_token() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' -X PUT \
    -H 'Content-Type: application/json' -d '{"status":"FAILING"}' \
    "$SUBSCRIPTION_BASE_URL/api/v1/subscriptions/current/simulated-payment-method")"
  if [ "$status" = "000" ]; then
    skip "live AC-3: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "401" ]; then
    pass "live AC-3: PUT /api/v1/subscriptions/current/simulated-payment-method without a token is 401"
  else
    fail "live AC-3: PUT /api/v1/subscriptions/current/simulated-payment-method without a token is 401 (got $status)"
  fi
}

check_demo_script_static
check_readme
check_adr
check_job
check_interval_property
check_payment_template
check_walkthrough
check_refuses_other_project
check_refuses_other_working_dir
check_refuses_quoted_username
check_live_payment_method_no_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
