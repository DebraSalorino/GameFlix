#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 31-catalog-data (spec.md AC-5, AC-6, AC-7).
#   AC-5  docs/evidence/run-31-catalog-data.txt records totalElements 94
#         for GET /api/v1/games?size=48.
#         Live (SKIP when catalog-service does not answer): GET
#         /api/v1/games/rows answers 200 (with jq: 12 newest and a
#         featured game), and GET /api/v1/games?size=48 reports
#         totalElements 94. The live part passes only after
#         scripts/demo-reset.sh and a deploy of this run's code.
#   AC-6  scripts/flow-check.sh keeps every expect_* line of main's
#         flow-check.sh, and has the new checks: /api/v1/games/rows,
#         and size=48 with 94.
#   AC-7  docs/api/catalog.openapi.json documents /api/v1/games/rows.
# AC-1 is scripts/verify.sh itself; AC-2, AC-3, AC-4 and the security
# half of AC-7 are catalog-service tests (SeedFileTest, DataSeederTest,
# GameServiceTest, GameRowsSecurityTest).
#
#   work/active/31-catalog-data/acceptance.sh
#
# Needs bash, git, grep, sed and curl; jq is optional. Never starts or
# stops the Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
EVIDENCE="docs/evidence/run-31-catalog-data.txt"
OPENAPI="docs/api/catalog.openapi.json"
CATALOG_URL="${CATALOG_BASE_URL:-http://localhost:8082}"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# --- AC-5: the evidence file records 94 visible games ---------------------------------------
check_evidence() {
  if [ ! -f "$EVIDENCE" ]; then
    fail "AC-5: $EVIDENCE exists"
    return
  fi
  # "totalElements":94 as JSON, or "totalElements 94" / "totalElements: 94" as text.
  if grep -Eq '"?totalElements"?[[:space:]]*[:=]?[[:space:]]*94([^0-9]|$)' "$EVIDENCE"; then
    pass "AC-5: $EVIDENCE records totalElements 94"
  else
    fail "AC-5: $EVIDENCE records totalElements 94"
  fi
}

# --- AC-6: the flow check keeps every check it had ------------------------------------------
check_flow_unchanged() {
  if ! git cat-file -e "main:$FLOW_CHECK" 2>/dev/null; then
    fail "AC-6: $FLOW_CHECK exists on main"
    return
  fi
  # Every line of main's flow-check that starts (after spaces) with expect_, spaces trimmed.
  local old_lines current missing line count
  old_lines="$(git show "main:$FLOW_CHECK" | grep -E '^[[:space:]]*expect_' | sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//')"
  current="$(sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//' "$FLOW_CHECK")"
  count="$(grep -c . <<< "$old_lines")"
  missing=0
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    # A here-string, not a pipe: with pipefail, grep -q stopping early can make printf fail with
    # SIGPIPE and a present line count as missing (run 30, assumptions.md A-4).
    if ! grep -Fxq -- "$line" <<< "$current"; then
      echo "      missing: $line"
      missing=$((missing + 1))
    fi
  done <<< "$old_lines"
  if [ "$missing" -eq 0 ]; then
    pass "AC-6: all $count expect_* lines of main's $FLOW_CHECK are still in it"
  else
    fail "AC-6: all $count expect_* lines of main's $FLOW_CHECK are still in it ($missing missing; a changed expected number must be listed in assumptions.md)"
  fi
}

# --- AC-6: the flow check has the two new checks --------------------------------------------
check_flow_additions() {
  if grep -Fq '/api/v1/games/rows' "$FLOW_CHECK"; then
    pass "AC-6: $FLOW_CHECK checks /api/v1/games/rows"
  else
    fail "AC-6: $FLOW_CHECK checks /api/v1/games/rows"
  fi
  if grep -Fq 'size=48' "$FLOW_CHECK" && grep -Eq '(^|[^0-9])94([^0-9]|$)' "$FLOW_CHECK"; then
    pass "AC-6: $FLOW_CHECK checks GET /api/v1/games?size=48 for 94 games"
  else
    fail "AC-6: $FLOW_CHECK checks GET /api/v1/games?size=48 for 94 games"
  fi
}

# --- AC-7: the contract documents the rows endpoint -----------------------------------------
check_openapi() {
  if [ ! -f "$OPENAPI" ]; then
    fail "AC-7: $OPENAPI exists"
    return
  fi
  if grep -Fq '"/api/v1/games/rows"' "$OPENAPI"; then
    pass "AC-7: $OPENAPI documents /api/v1/games/rows"
  else
    fail "AC-7: $OPENAPI documents /api/v1/games/rows"
  fi
}

# --- AC-5 live: the running catalog-service ------------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$CATALOG_URL/actuator/health"; then
    skip "AC-5 live: catalog-service does not answer at $CATALOG_URL (stack down)"
    return
  fi

  local body code total
  body="$(curl -s --max-time 20 -w $'\n%{http_code}' "$CATALOG_URL/api/v1/games/rows")"
  code="${body##*$'\n'}"
  body="${body%$'\n'*}"
  if [ "$code" = "200" ]; then
    pass "AC-5 live: GET /api/v1/games/rows answers 200 without a token"
    if command -v jq >/dev/null 2>&1; then
      if jq -e '(.newest | length) == 12 and .featured != null' >/dev/null 2>&1 <<< "$body"; then
        pass "AC-5 live: rows has 12 newest and a featured game"
      else
        fail "AC-5 live: rows has 12 newest and a featured game"
      fi
    else
      skip "AC-5 live: jq is not installed, newest count not checked"
    fi
  else
    fail "AC-5 live: GET /api/v1/games/rows answers 200 without a token (got $code)"
  fi

  body="$(curl -s --max-time 20 "$CATALOG_URL/api/v1/games?size=48")"
  total="$(grep -oE '"totalElements"[[:space:]]*:[[:space:]]*[0-9]+' <<< "$body" | grep -oE '[0-9]+$')"
  if [ "$total" = "94" ]; then
    pass "AC-5 live: GET /api/v1/games?size=48 reports totalElements 94"
  else
    fail "AC-5 live: GET /api/v1/games?size=48 reports totalElements 94 (got ${total:-nothing}; needs scripts/demo-reset.sh and this run deployed)"
  fi
}

check_evidence
check_flow_unchanged
check_flow_additions
check_openapi
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
