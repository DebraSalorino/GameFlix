#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 19-cache-and-overrides that the JUnit tests
# cannot make (spec.md contract): the V7 migration, the cache property,
# the records (KNOWN_LIMITATIONS, TD-08, walkthrough), the flow-check
# outage step; and one live check that the Subscription Service is up.
# AC-1 is CatalogClientCacheTest; AC-2 is EntitlementServiceTest (run 19
# section); AC-4 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/19-cache-and-overrides/acceptance.sh
#
# The live check needs the Compose stack running (scripts/verify.sh starts it).
# A check whose service is not available prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# .env is never read or printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

SUBSCRIPTION_BASE_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
MIGRATION="subscription-service/src/main/resources/db/migration/V7__entitlement_override.sql"
PROPERTIES="subscription-service/src/main/resources/application.properties"
LIMITATIONS="docs/KNOWN_LIMITATIONS.md"
TECH_DEBT="docs/TECH_DEBT.md"
FLOW_CHECK="scripts/flow-check.sh"
WALKTHROUGH="docs/walkthroughs/cache-and-overrides.md"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static; SPEC-R2 7.1): V7__entitlement_override.sql exists, creates the table
# entitlement_override and has every column of the contract.
check_migration() {
  if [ ! -f "$MIGRATION" ]; then
    fail "contract: $MIGRATION exists"
    return
  fi
  pass "contract: $MIGRATION exists"
  if grep -qi 'CREATE TABLE `\{0,1\}entitlement_override' "$MIGRATION"; then
    pass "contract: V7 creates table entitlement_override"
  else
    fail "contract: V7 creates table entitlement_override"
  fi
  local column
  for column in user_id game_id reason expires_at created_by created_at; do
    if grep -q "$column" "$MIGRATION"; then
      pass "contract: V7 has column $column"
    else
      fail "contract: V7 has column $column"
    fi
  done
}

# Contract (static; conventions: every setting has a comment): application.properties sets
# gameflix.entitlement.cache-seconds from ENTITLEMENT_CACHE_SECONDS, with a comment line above it.
check_cache_property() {
  local line
  line="$(grep -n '^gameflix\.entitlement\.cache-seconds=' "$PROPERTIES" 2>/dev/null | head -1 | cut -d: -f1)"
  if [ -z "$line" ]; then
    fail "contract: $PROPERTIES sets gameflix.entitlement.cache-seconds"
    return
  fi
  if grep -q '^gameflix\.entitlement\.cache-seconds=.*ENTITLEMENT_CACHE_SECONDS' "$PROPERTIES"; then
    pass "contract: cache-seconds reads ENTITLEMENT_CACHE_SECONDS"
  else
    fail "contract: cache-seconds reads ENTITLEMENT_CACHE_SECONDS"
  fi
  local above
  above="$(sed -n "$((line - 1))p" "$PROPERTIES")"
  if [ "$line" -gt 1 ] && printf '%s' "$above" | grep -q '^#'; then
    pass "contract: cache-seconds has a comment line above it"
  else
    fail "contract: cache-seconds has a comment line above it"
  fi
}

# AC-3 (static; idea.md Constraints): KNOWN_LIMITATIONS records the up-to-60-seconds delay of the
# access rules cache: one line names both the cache and "60 seconds" (another row already says
# "60 seconds" about the lifecycle job, so the two words must be on the same line).
check_known_limitations() {
  if grep -i 'cache' "$LIMITATIONS" 2>/dev/null | grep -q '60 seconds'; then
    pass "AC-3: $LIMITATIONS mentions the access rules cache and 60 seconds"
  else
    fail "AC-3: $LIMITATIONS mentions the access rules cache and 60 seconds"
  fi
}

# AC-3 (static; idea.md "Update TD-08"): the TD-08 row mentions the cache and no longer says there
# is no entitlement cache.
check_td08() {
  local row
  row="$(grep '^| TD-08 ' "$TECH_DEBT" 2>/dev/null)"
  if [ -z "$row" ]; then
    fail "AC-3: $TECH_DEBT has a TD-08 row"
    return
  fi
  if printf '%s' "$row" | grep -qi 'cache' && ! printf '%s' "$row" | grep -q 'there is no entitlement cache'; then
    pass "AC-3: TD-08 updated for the cache"
  else
    fail "AC-3: TD-08 updated for the cache (still says there is no entitlement cache)"
  fi
}

# AC-4 (static; idea.md "Done when" 4): flow-check.sh makes catalog-service unreachable for the
# outage step. (Changed in run 20: it now pauses the container instead of stopping it, because a
# restart left Auth unable to reach Catalog for a while; see work/done/20-admin-catalog.)
check_flow_check() {
  if grep -q 'docker compose pause catalog-service' "$FLOW_CHECK" 2>/dev/null; then
    pass "AC-4: $FLOW_CHECK makes catalog-service unreachable (pause)"
  else
    fail "AC-4: $FLOW_CHECK makes catalog-service unreachable (pause)"
  fi
}

# Records (static): the walkthrough of a cached play and an override exists (docs/conventions.md).
check_walkthrough() {
  if [ -f "$WALKTHROUGH" ]; then
    pass "records: $WALKTHROUGH exists"
  else
    fail "records: $WALKTHROUGH exists"
  fi
}

# Live: the Subscription Service (with the V7 migration applied) reports healthy. SKIP when it is
# not reachable.
check_live_health() {
  local status
  status="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$SUBSCRIPTION_BASE_URL/actuator/health")"
  if [ "$status" = "000" ]; then
    skip "live: $SUBSCRIPTION_BASE_URL not reachable (start the stack)"
  elif [ "$status" = "200" ]; then
    pass "live: GET /actuator/health is 200"
  else
    fail "live: GET /actuator/health is 200 (got $status)"
  fi
}

check_migration
check_cache_property
check_known_limitations
check_td08
check_flow_check
check_walkthrough
check_live_health

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
