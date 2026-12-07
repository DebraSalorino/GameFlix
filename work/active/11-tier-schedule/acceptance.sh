#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 11-tier-schedule (spec.md AC-1, AC-2, AC-5;
# AC-4's migration shape). The full rules are GameServiceTest,
# GameDetailJsonTest and GamePageTierChangeWebTest; "scripts/verify.sh
# passes" (AC-6) is checked by verify.sh itself.
#
#   work/active/11-tier-schedule/acceptance.sh
#
# Static checks read the V3 migration and Game.java. The live checks need
# the catalog running (scripts/verify.sh starts the stack);
# CATALOG_BASE_URL overrides http://localhost:8082. If it does not answer,
# the live checks print SKIP, not PASS. The database check needs this
# project's Compose MySQL; if docker is not available it prints SKIP.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written to the stack. SECURITY: .env is never read or
# printed; the MySQL password stays inside the container's environment.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

CATALOG_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
MIGRATION="catalog-service/src/main/resources/db/migration/V3__tier_schedule.sql"
GAME_JAVA="catalog-service/src/main/java/com/gameflix/catalog/Game.java"
SEEDED_MOVER="Hollow Crown of Vael"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# AC-4 (static): V3 creates tier_schedule, copies each game's tier into it
# with an INSERT, and drops game.tier_rank. Matching ignores letter case.
check_migration() {
  if [ ! -f "$MIGRATION" ]; then
    fail "AC-4 $MIGRATION exists"
    return
  fi
  pass "AC-4 $MIGRATION exists"
  if grep -Eiq 'CREATE TABLE[[:space:]]+`?tier_schedule' "$MIGRATION"; then
    pass "AC-4 V3 has CREATE TABLE tier_schedule"
  else
    fail "AC-4 V3 has CREATE TABLE tier_schedule"
  fi
  if grep -Eiq 'INSERT[[:space:]]+INTO' "$MIGRATION"; then
    pass "AC-4 V3 copies the tiers with an INSERT"
  else
    fail "AC-4 V3 copies the tiers with an INSERT"
  fi
  if grep -Eiq 'DROP[[:space:]]+COLUMN[[:space:]]+`?tier_rank' "$MIGRATION"; then
    pass "AC-4 V3 has DROP COLUMN tier_rank"
  else
    fail "AC-4 V3 has DROP COLUMN tier_rank"
  fi
}

# Contract (static): the Game entity no longer has a tierRank field.
check_game_entity() {
  # A field ("private int tierRank") or getter ("getTierRank"); the parameter name of
  # addTierEntry(int tierRank, ...) is part of the contract and does not count.
  if grep -qE 'private int tierRank|getTierRank' "$GAME_JAVA"; then
    fail "Contract: Game.java has no \"tierRank\" field or getter"
  else
    pass "Contract: Game.java has no \"tierRank\" field or getter"
  fi
}

# Reads JSON on stdin and prints the id of the first game whose title is
# (mode "is") or is not (mode "not") $2. Prints nothing if none matches.
# $1 = mode, $2 = title.
game_id_by_title() {
  python3 -I -c '
import json, sys
mode, title = sys.argv[1], sys.argv[2]
try:
    games = json.load(sys.stdin).get("content", [])
except Exception:
    games = []
for game in games:
    if (game.get("title") == title) == (mode == "is"):
        print(game.get("gameId"))
        break
' "$1" "$2"
}

# Reads one game detail JSON on stdin and prints its upcomingTierChange:
# "MISSING" if the key is absent, "null" if null, else "tierRank effectiveFrom".
upcoming_of() {
  python3 -I -c '
import json, sys
try:
    detail = json.load(sys.stdin)
except Exception:
    print("MISSING")
    sys.exit(0)
if "upcomingTierChange" not in detail:
    print("MISSING")
elif detail["upcomingTierChange"] is None:
    print("null")
else:
    change = detail["upcomingTierChange"]
    print(str(change.get("tierRank")) + " " + str(change.get("effectiveFrom")))
'
}

# AC-2 and AC-5 (live): the catalog lists games (size=48, the largest page
# GameSearchParams allows); Hollow Crown of Vael has an
# upcoming change to tier 2; another seeded game has upcomingTierChange null.
check_live() {
  local list status hollow_id other_id hollow other
  list="$(curl -s --max-time 10 -w '\n%{http_code}' "$CATALOG_URL/api/v1/games?size=48" 2>/dev/null)"
  status="$(printf '%s' "$list" | tail -n 1)"
  list="$(printf '%s' "$list" | sed '$d')"
  if [ -z "$status" ] || [ "$status" = "000" ]; then
    skip "AC-2 live: catalog not reachable at $CATALOG_URL (start the stack)"
    skip "AC-5 live: $SEEDED_MOVER moves to tier 2"
    skip "AC-2 live: another game's upcomingTierChange is null"
    return
  fi

  hollow_id="$(printf '%s' "$list" | game_id_by_title is "$SEEDED_MOVER")"
  other_id="$(printf '%s' "$list" | game_id_by_title not "$SEEDED_MOVER")"
  if [ "$status" = "200" ] && [ -n "$other_id" ]; then
    pass "AC-2 live: GET /api/v1/games?size=48 → 200 with games"
  else
    fail "AC-2 live: GET /api/v1/games?size=48 → 200 with games (got $status)"
  fi

  if [ -z "$hollow_id" ]; then
    fail "AC-5 live: $SEEDED_MOVER is in the catalog list"
  else
    hollow="$(curl -s --max-time 10 "$CATALOG_URL/api/v1/games/$hollow_id" 2>/dev/null | upcoming_of)"
    if [ "${hollow%% *}" = "2" ]; then
      pass "AC-5 live: $SEEDED_MOVER (id $hollow_id) upcomingTierChange.tierRank = 2 ($hollow)"
    else
      fail "AC-5 live: $SEEDED_MOVER (id $hollow_id) upcomingTierChange.tierRank = 2 (got $hollow)"
    fi
  fi

  if [ -z "$other_id" ]; then
    fail "AC-2 live: another game exists to check upcomingTierChange null"
  else
    other="$(curl -s --max-time 10 "$CATALOG_URL/api/v1/games/$other_id" 2>/dev/null | upcoming_of)"
    if [ "$other" = "null" ]; then
      pass "AC-2 live: game $other_id upcomingTierChange is null"
    else
      fail "AC-2 live: game $other_id upcomingTierChange is null (got $other)"
    fi
  fi
}

# AC-5 (database): every game has at least one tier_schedule row. Runs in
# this project's Compose MySQL only; the root password is read inside the
# container, never here.
check_database() {
  local count
  if ! command -v docker >/dev/null 2>&1 || ! docker compose ps --status running mysql 2>/dev/null | grep -q mysql; then
    skip "AC-5 db: this project's Compose MySQL is not running"
    return
  fi
  count="$(docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -e "SELECT COUNT(*) FROM catalog.game g WHERE NOT EXISTS (SELECT 1 FROM catalog.tier_schedule t WHERE t.game_id=g.id)"' < /dev/null 2>/dev/null | tr -d '[:space:]')"
  if [ "$count" = "0" ]; then
    pass "AC-5 db: every game has a tier_schedule row"
  else
    fail "AC-5 db: every game has a tier_schedule row (games without one: ${count:-query failed})"
  fi
}

check_migration
check_game_entity
check_live
check_database

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
