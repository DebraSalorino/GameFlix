#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 06-refresh-tokens that the JUnit tests cannot
# make (spec.md AC-1, AC-3, AC-9, AC-10, plus a live end-to-end refresh
# check against the running stack). AC-1 to AC-5 are RefreshTokenServiceTest
# and TokenServiceTest; AC-6 is AuthApiTests; AC-7 and AC-8 are
# RefreshInterceptorTest, RefreshFlowWebTest and ServiceErrorHandlerTest.
#
#   work/active/06-refresh-tokens/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live check registers one throwaway user (unique name) on the running
# auth service; nothing else is written. SECURITY: tokens and .env values
# are never printed; response bodies that hold tokens stay in temp files
# that are deleted on exit.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="http://localhost:8080"
MIGRATION="auth-service/src/main/resources/db/migration/V5__refresh_token.sql"
FLOW_CHECK="scripts/flow-check.sh"
GENERIC_401='{"message":"Please sign in again"}'

PASSED=0
FAILED=0
SKIPPED=0

# Temp files for bodies that hold tokens; removed whatever happens.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Runs one SQL statement as root inside the mysql container; prints the rows
# without headers. The password is read inside the container, never printed.
# $1 must not contain single quotes (use double quotes for SQL strings).
sql() {
  docker compose exec -T mysql sh -c \
    "MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -N -e '$1'" < /dev/null 2>/dev/null
}

# Prints the value of one string field of a JSON file (simple flat JSON, as
# the auth service returns). $1 = file, $2 = field name. Prints nothing if absent.
json_field() {
  sed -n "s/.*\"$2\":\"\\([^\"]*\\)\".*/\\1/p" "$1"
}

# POSTs a JSON body to the auth service, writes the response body to a file
# and prints only the HTTP status. $1 = path, $2 = JSON body, $3 = output file.
post_json() {
  curl -s --max-time 10 -o "$3" -w '%{http_code}' \
    -H 'Content-Type: application/json' -d "$2" "$AUTH_URL$1"
}

# AC-1 / AC-10 (static): V5__refresh_token.sql exists and creates the
# refresh_token table with token_hash and family_id.
check_v5_file() {
  if [ ! -f "$MIGRATION" ]; then
    fail "AC-1 $MIGRATION exists"
    return
  fi
  pass "AC-1 $MIGRATION exists"
  local word
  for word in refresh_token token_hash family_id; do
    if grep -q "$word" "$MIGRATION"; then
      pass "AC-1 V5__refresh_token.sql mentions $word"
    else
      fail "AC-1 V5__refresh_token.sql mentions $word"
    fi
  done
}

# AC-10 (static): the design is recorded in docs/adr/ADR-006*.md.
check_adr() {
  local found
  found="$(ls docs/adr/ADR-006*.md 2>/dev/null | head -1)"
  if [ -n "$found" ]; then
    pass "AC-10 ADR-006 exists ($found)"
  else
    fail "AC-10 docs/adr/ADR-006*.md exists"
  fi
}

# AC-9 (static): flow-check.sh mentions gf_token on a line that removes it
# from the cookie jar (a sed or grep -v edit of the jar), so it can prove the
# refresh cookie alone restores the session on /account.
check_flow_check() {
  if [ ! -f "$FLOW_CHECK" ]; then
    fail "AC-9 $FLOW_CHECK exists"
    return
  fi
  if grep -E 'gf_token' "$FLOW_CHECK" | grep -Eq 'sed|grep -v'; then
    pass "AC-9 flow-check.sh deletes gf_token from the cookie jar"
  else
    fail "AC-9 flow-check.sh deletes gf_token from the cookie jar"
  fi
  if grep -q '/account' "$FLOW_CHECK" && grep -q 'gf_refresh' "$FLOW_CHECK"; then
    pass "AC-9 flow-check.sh mentions gf_refresh and /account"
  else
    fail "AC-9 flow-check.sh mentions gf_refresh and /account"
  fi
}

# AC-1 (live): the auth schema's Flyway history has version 5 applied
# successfully. SKIP if mysql is down.
check_v5_applied() {
  if ! sql 'SELECT 1' | grep -q 1; then
    skip "AC-1 live: mysql container not reachable (start the stack)"
    return
  fi
  if [ "$(sql 'SELECT success FROM auth.flyway_schema_history WHERE version="5"')" = "1" ]; then
    pass "AC-1 auth: flyway version 5 applied"
  else
    fail "AC-1 auth: flyway version 5 applied"
  fi
}

# AC-1, AC-2, AC-3 (live): a fresh user logs in and gets a refresh token;
# refresh with it is 200; replaying it is 401 with the exact body; the
# database holds the token's SHA-256 hash and never the raw token.
check_live_refresh() {
  local suffix username email password status raw_a hash_a count
  if [ "$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$AUTH_URL/actuator/health")" = "000" ]; then
    skip "live refresh: auth service not reachable (start the stack)"
    return
  fi

  suffix="$(date +%s)$RANDOM"
  username="refresh$suffix"
  email="refresh$suffix@example.test"
  password="correct-horse-battery"

  status="$(post_json /api/auth/register \
    "{\"username\":\"$username\",\"email\":\"$email\",\"password\":\"$password\"}" "$TMP_DIR/register.json")"
  if [ "$status" != "201" ]; then
    fail "live refresh: could not register the test user (HTTP $status)"
    return
  fi

  # Login: the body holds tokens, so it stays in a temp file.
  status="$(post_json /api/auth/login \
    "{\"email\":\"$email\",\"password\":\"$password\"}" "$TMP_DIR/login.json")"
  raw_a="$(json_field "$TMP_DIR/login.json" refreshToken)"
  if [ "$status" = "200" ] && printf '%s' "$raw_a" | grep -Eq '^[A-Za-z0-9_-]{43}$' \
     && grep -q '"refreshExpiresAt"' "$TMP_DIR/login.json" \
     && grep -q '"accessToken"' "$TMP_DIR/login.json"; then
    pass "AC-1 live: login returns accessToken, a 43-character refreshToken and refreshExpiresAt"
  else
    fail "AC-1 live: login returns accessToken, a 43-character refreshToken and refreshExpiresAt (HTTP $status)"
    return
  fi

  # SECURITY: the database stores the SHA-256 hash, never the raw token.
  if sql 'SELECT 1' | grep -q 1; then
    hash_a="$(printf %s "$raw_a" | shasum -a 256 | cut -d' ' -f1)"
    count="$(sql "SELECT COUNT(*) FROM auth.refresh_token WHERE token_hash = \"$hash_a\"")"
    if [ "$count" = "1" ]; then
      pass "AC-1 live: exactly one refresh_token row has the token's SHA-256 hash"
    else
      fail "AC-1 live: exactly one refresh_token row has the token's SHA-256 hash (found ${count:-none})"
    fi
    count="$(sql "SELECT COUNT(*) FROM auth.refresh_token WHERE token_hash = \"$raw_a\"")"
    if [ "$count" = "0" ]; then
      pass "AC-1 live: no refresh_token row stores the raw token"
    else
      fail "AC-1 live: no refresh_token row stores the raw token (found ${count:-none})"
    fi
  else
    skip "AC-1 live: mysql container not reachable for the hash check"
  fi

  # Refresh with A: 200 with a new pair (body kept private).
  status="$(post_json /api/v1/auth/refresh "{\"refreshToken\":\"$raw_a\"}" "$TMP_DIR/refresh.json")"
  if [ "$status" = "200" ] && grep -q '"refreshToken"' "$TMP_DIR/refresh.json"; then
    pass "AC-2 live: refresh with the login's token → 200 with a new refresh token"
  else
    fail "AC-2 live: refresh with the login's token → 200 with a new refresh token (HTTP $status)"
  fi

  # Replay A: 401 with exactly the generic body (it holds no token, so it may be compared).
  status="$(post_json /api/v1/auth/refresh "{\"refreshToken\":\"$raw_a\"}" "$TMP_DIR/replay.json")"
  if [ "$status" = "401" ] && [ "$(cat "$TMP_DIR/replay.json")" = "$GENERIC_401" ]; then
    pass "AC-3 live: replaying the first token → 401 $GENERIC_401"
  else
    fail "AC-3 live: replaying the first token → 401 $GENERIC_401 (got HTTP $status)"
  fi
}

check_v5_file
check_adr
check_flow_check
check_v5_applied
check_live_refresh

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
