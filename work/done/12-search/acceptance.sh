#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 12-search that the JUnit tests cannot make
# (spec.md contract: the two methods live in GameService, no new library
# (D-70), and a live search against the running stack). AC-1 to AC-5 are
# GameServiceTest; AC-6 is flow-check.sh plus scripts/verify.sh.
#
#   work/active/12-search/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written: every live check is a GET.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

CATALOG_BASE_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
WEB_BASE_URL="${WEB_BASE_URL:-http://localhost:8081}"
SERVICE="catalog-service/src/main/java/com/gameflix/catalog/GameService.java"
POM="catalog-service/pom.xml"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Contract (static): GameService.java holds both search methods (D-36: no new class).
check_methods_in_game_service() {
  local name
  for name in editDistance searchScore; do
    if grep -q "$name" "$SERVICE"; then
      pass "contract: GameService.java contains $name"
    else
      fail "contract: GameService.java contains $name"
    fi
  done
}

# Prints the sorted <artifactId> of every <dependency> in the pom read from stdin.
dependency_ids() {
  python3 -I -c '
import sys, xml.etree.ElementTree as ET
root = ET.fromstring(sys.stdin.read())
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
ids = sorted(d.findtext("m:artifactId", default="", namespaces=ns) for d in root.iter("{http://maven.apache.org/POM/4.0.0}dependency"))
print("\n".join(ids))
'
}

# D-70 (static): catalog-service/pom.xml adds no dependency compared with main.
check_no_new_dependency() {
  local before after added
  if ! before="$(git show main:"$POM" 2>/dev/null | dependency_ids)"; then
    fail "D-70: could not read $POM on main"
    return
  fi
  after="$(dependency_ids < "$POM")"
  added="$(comm -13 <(printf '%s\n' "$before") <(printf '%s\n' "$after"))"
  if [ -z "$added" ]; then
    pass "D-70: no new dependency in $POM"
  else
    fail "D-70: no new dependency in $POM (added: $(echo "$added" | tr '\n' ' '))"
  fi
}

# Sends GET to the catalog search and prints one JSON value. $1 = query string
# (already URL-safe), $2 = python expression over the parsed body `d`.
catalog_value() {
  curl -s --max-time 10 "$CATALOG_BASE_URL/api/v1/games?$1" \
    | python3 -I -c "import sys, json
try:
    d = json.load(sys.stdin)
    print($2)
except Exception:
    print('<unreadable>')"
}

# AC-1, AC-2 (live): the typo, the prefix and the no-match examples against the running catalog.
check_live_catalog() {
  local value
  if [ "$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$CATALOG_BASE_URL/api/v1/games")" = "000" ]; then
    skip "live catalog: $CATALOG_BASE_URL not reachable (start the stack)"
    return
  fi

  value="$(catalog_value 'q=embr' "d['content'][0]['title'] if d['content'] else '<empty>'")"
  if [ "$value" = "Ember Wastes Run" ]; then
    pass "live AC-1: q=embr first title is Ember Wastes Run"
  else
    fail "live AC-1: q=embr first title is Ember Wastes Run (got $value)"
  fi

  value="$(catalog_value 'q=ember' "d['content'][0]['title'] if d['content'] else '<empty>'")"
  if [ "$value" = "Ember Wastes Run" ]; then
    pass "live AC-2: q=ember first title is Ember Wastes Run"
  else
    fail "live AC-2: q=ember first title is Ember Wastes Run (got $value)"
  fi

  value="$(catalog_value 'q=xyz' "d['totalElements']")"
  if [ "$value" = "0" ]; then
    pass "live AC-1: q=xyz totalElements 0"
  else
    fail "live AC-1: q=xyz totalElements 0 (got $value)"
  fi
}

# AC-6 (live): the web home page searched for "embr" shows Ember Wastes Run.
check_live_web() {
  local body status
  body="$(mktemp)"
  status="$(curl -s --max-time 10 -o "$body" -w '%{http_code}' "$WEB_BASE_URL/?q=embr")"
  if [ "$status" = "000" ]; then
    skip "live web: $WEB_BASE_URL not reachable (start the stack)"
  elif grep -q "Ember Wastes Run" "$body"; then
    pass "live AC-6: GET /?q=embr shows Ember Wastes Run"
  else
    fail "live AC-6: GET /?q=embr shows Ember Wastes Run (HTTP $status)"
  fi
  rm -f "$body"
}

check_methods_in_game_service
check_no_new_dependency
check_live_catalog
check_live_web

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
