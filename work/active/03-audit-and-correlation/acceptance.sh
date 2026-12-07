#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 03-audit-and-correlation that the JUnit tests
# cannot make (spec.md AC-7, AC-8, AC-9). AC-1 to AC-6 are JUnit tests.
#
#   work/active/03-audit-and-correlation/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# It only reads: no data is written, nothing is started or stopped.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Runs one SQL statement as root inside the mysql container; prints the rows
# without headers. The password is read inside the container, never printed.
sql() {
  docker compose exec -T mysql sh -c \
    "MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -N -e '$1'" < /dev/null 2>/dev/null
}

# AC-7 (static): each service has the V2__audit_log.sql migration file.
check_v2_files() {
  local svc
  for svc in auth-service catalog-service subscription-service; do
    if [ -f "$svc/src/main/resources/db/migration/V2__audit_log.sql" ]; then
      pass "AC-7 $svc has V2__audit_log.sql"
    else
      fail "AC-7 $svc has V2__audit_log.sql"
    fi
  done
}

# AC-7 (live): each schema's Flyway history has version 2 applied successfully,
# and the audit_log table exists. SKIP if the mysql container is not running.
check_v2_applied() {
  if ! sql 'SELECT 1' | grep -q 1; then
    skip "AC-7 live: mysql container not reachable (start the stack)"
    return
  fi
  local schema
  for schema in auth catalog subscription; do
    if [ "$(sql "SELECT success FROM $schema.flyway_schema_history WHERE version=\"2\"")" = "1" ]; then
      pass "AC-7 $schema: flyway version 2 applied"
    else
      fail "AC-7 $schema: flyway version 2 applied"
    fi
    if sql "SHOW TABLES IN $schema LIKE \"audit_log\"" | grep -qx 'audit_log'; then
      pass "AC-7 $schema: audit_log table exists"
    else
      fail "AC-7 $schema: audit_log table exists"
    fi
  done
}

# AC-8 (static): flow-check.sh sends the header and uses all three base URLs.
check_flow_check_text() {
  local word
  for word in X-Correlation-Id AUTH_BASE_URL CATALOG_BASE_URL SUBSCRIPTION_BASE_URL; do
    if grep -q "$word" scripts/flow-check.sh; then
      pass "AC-8 flow-check.sh mentions $word"
    else
      fail "AC-8 flow-check.sh mentions $word"
    fi
  done
}

# AC-8 (live): a service echoes the X-Correlation-Id it was sent.
# $1 = URL. SKIP if the service does not answer at all.
check_echo() {
  local url="$1" headers
  headers="$(curl -sI --max-time 10 -H 'X-Correlation-Id: acc-check-1' "$url")"
  if [ -z "$headers" ]; then
    skip "AC-8 $url not reachable (start the stack)"
    return
  fi
  if printf '%s' "$headers" | tr -d '\r' | grep -qi '^X-Correlation-Id: acc-check-1$'; then
    pass "AC-8 $url echoes X-Correlation-Id"
  else
    fail "AC-8 $url echoes X-Correlation-Id"
  fi
}

# AC-9 (static): this run adds no <dependency> to any pom.xml compared with main.
check_no_new_dependency() {
  if git diff main -- '*/pom.xml' | grep -q '^+.*<dependency>'; then
    fail "AC-9 no new dependency in any pom.xml"
  else
    pass "AC-9 no new dependency in any pom.xml"
  fi
}

# AC-9 (static): no feature calls record(...) yet; only the Audit* classes may.
check_no_record_callers() {
  local callers
  callers="$(git grep -n 'auditService.record\|\.record(' -- '*/src/main' | grep -v '/Audit[A-Za-z]*\.java:')"
  if [ -z "$callers" ]; then
    pass "AC-9 no caller of record(...) outside the Audit* classes"
  else
    fail "AC-9 no caller of record(...) outside the Audit* classes:"
    echo "$callers"
  fi
}

check_v2_files
check_v2_applied
check_flow_check_text
check_echo "http://localhost:8082/api/v1/genres"
check_echo "http://localhost:8083/api/v1/plans"
check_echo "http://localhost:8080/actuator/health"
check_no_new_dependency
check_no_record_callers

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
