#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 08-rate-limiting that the JUnit tests cannot
# make (spec.md AC-5 and the static parts of AC-4, plus one live check
# that the sign-in page still answers). AC-1 is RateLimiterTest; AC-2,
# AC-3 and AC-4 are RateLimitWebTest.
#
#   work/active/08-rate-limiting/acceptance.sh
#
# The live check needs the Compose stack running (scripts/verify.sh starts
# it). A live check whose service does not answer at all prints SKIP, not
# PASS. It sends one GET only, so it never uses up a rate limit.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# SECURITY: .env is never read or printed by this script.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

WEB_URL="http://localhost:8081"
PROPERTIES="web-frontend/src/main/resources/application.properties"
TEMPLATE="web-frontend/src/main/resources/templates/too-many-attempts.html"
ENV_EXAMPLE=".env.example"
COMPOSE="compose.yaml"
MAKE_ENV="scripts/make-env.sh"
FLOW_CHECK="scripts/flow-check.sh"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# AC-5: each of the three limit properties is in application.properties with
# its variable and SRS default, and the line just above it is a comment.
# $1 = property name, $2 = variable, $3 = default.
check_one_property() {
  local line="$1=\${$2:$3}"
  local number
  number="$(grep -nF -x "$line" "$PROPERTIES" | head -1 | cut -d: -f1)"
  if [ -z "$number" ]; then
    fail "AC-5 $PROPERTIES has $line"
    return
  fi
  if [ "$number" -gt 1 ] && sed -n "$((number - 1))p" "$PROPERTIES" | grep -q '^#'; then
    pass "AC-5 $PROPERTIES has $line, with a comment above it"
  else
    fail "AC-5 $PROPERTIES: $line is not directly preceded by a # comment"
  fi
}

# AC-5: the three properties (login per account 15, per address 30,
# registration per address 3).
check_properties() {
  check_one_property gameflix.rate-limit.login-per-account RATE_LIMIT_LOGIN_PER_ACCOUNT 15
  check_one_property gameflix.rate-limit.login-per-ip RATE_LIMIT_LOGIN_PER_IP 30
  check_one_property gameflix.rate-limit.register-per-ip RATE_LIMIT_REGISTER_PER_IP 3
}

# AC-5: .env.example carries the three variables at the SRS values.
check_env_example() {
  local entry
  for entry in RATE_LIMIT_LOGIN_PER_ACCOUNT=15 RATE_LIMIT_LOGIN_PER_IP=30 RATE_LIMIT_REGISTER_PER_IP=3; do
    if grep -qx "$entry" "$ENV_EXAMPLE"; then
      pass "AC-5 $ENV_EXAMPLE has $entry"
    else
      fail "AC-5 $ENV_EXAMPLE has $entry"
    fi
  done
}

# AC-5: compose.yaml passes the three variables to the web frontend.
check_compose() {
  local variable
  for variable in RATE_LIMIT_LOGIN_PER_ACCOUNT RATE_LIMIT_LOGIN_PER_IP RATE_LIMIT_REGISTER_PER_IP; do
    if grep -q "$variable" "$COMPOSE"; then
      pass "AC-5 $COMPOSE mentions $variable"
    else
      fail "AC-5 $COMPOSE mentions $variable"
    fi
  done
}

# AC-5 (D-87): make-env.sh writes the high local values for all three limits.
check_make_env() {
  local entry
  for entry in RATE_LIMIT_LOGIN_PER_ACCOUNT=100 RATE_LIMIT_LOGIN_PER_IP=100 RATE_LIMIT_REGISTER_PER_IP=100; do
    if grep -qF "$entry" "$MAKE_ENV"; then
      pass "AC-5 $MAKE_ENV writes $entry"
    else
      fail "AC-5 $MAKE_ENV writes $entry"
    fi
  done
}

# AC-4 (static): the 429 page exists, keeps the landmarks and has the text.
check_template() {
  if [ ! -f "$TEMPLATE" ]; then
    fail "AC-4 $TEMPLATE exists"
    return
  fi
  pass "AC-4 $TEMPLATE exists"
  local marker
  for marker in "<header" "<main" "<footer" "Too many attempts"; do
    if grep -qF "$marker" "$TEMPLATE"; then
      pass "AC-4 $TEMPLATE contains $marker"
    else
      fail "AC-4 $TEMPLATE contains $marker"
    fi
  done
}

# AC-5 (constraint): flow-check.sh states which register limit it needs.
check_flow_check() {
  if grep -q "RATE_LIMIT_REGISTER_PER_IP" "$FLOW_CHECK"; then
    pass "AC-5 $FLOW_CHECK mentions RATE_LIMIT_REGISTER_PER_IP"
  else
    fail "AC-5 $FLOW_CHECK mentions RATE_LIMIT_REGISTER_PER_IP"
  fi
}

# Constraint (D-72): the in-memory, per-container limits are recorded in
# KNOWN_LIMITATIONS.md and TECH_DEBT.md.
check_records() {
  local file
  for file in docs/KNOWN_LIMITATIONS.md docs/TECH_DEBT.md; do
    if grep -qi "rate limit" "$file"; then
      pass "D-72 $file mentions rate limits"
    else
      fail "D-72 $file mentions rate limits"
    fi
  done
}

# D-87 is in the decision log.
check_decision_log() {
  if grep -q '^|.*D-87' DECISION_LOG.md; then
    pass "D-87 DECISION_LOG.md has a D-87 row"
  else
    fail "D-87 DECISION_LOG.md has a D-87 row"
  fi
}

# Live: the running web frontend still serves the sign-in form (a GET is
# never limited). One request only.
check_live_login_page() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$WEB_URL/login")"
  if [ "$status" = "000" ]; then
    skip "live: GET $WEB_URL/login (web frontend not running)"
    return
  fi
  if [ "$status" = "200" ]; then
    pass "live: GET $WEB_URL/login → 200"
  else
    fail "live: GET $WEB_URL/login → 200 (got HTTP $status)"
  fi
}

check_properties
check_env_example
check_compose
check_make_env
check_template
check_flow_check
check_records
check_decision_log
check_live_login_page

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
