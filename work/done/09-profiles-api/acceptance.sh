#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 09-profiles-api (spec.md AC-1, AC-2, AC-5,
# AC-6, AC-7 against the running stack, plus a static check of the V8
# migration). The full rules are ProfileServiceTest and ProfileApiTests;
# AC-9 is scripts/verify.sh.
#
#   work/active/09-profiles-api/acceptance.sh
#
# Live checks need the auth service running (scripts/verify.sh starts the
# stack); AUTH_BASE_URL overrides http://localhost:8080. If the service does
# not answer at all, the live checks print SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live checks register two throwaway users (unique names); nothing else
# is written. SECURITY: tokens and .env values are never printed; response
# bodies that hold tokens stay in temp files that are deleted on exit.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="${AUTH_BASE_URL:-http://localhost:8080}"
MIGRATION="auth-service/src/main/resources/db/migration/V8__profile.sql"
PASSWORD="correct-horse-battery"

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

# Prints one top-level field of a JSON file (strings and numbers; empty if
# absent or null). $1 = file, $2 = field name.
json_field() {
  python3 -I -c 'import json,sys
d=json.load(open(sys.argv[1]))
v=d.get(sys.argv[2]) if isinstance(d,dict) else None
print("" if v is None else v)' "$1" "$2" 2>/dev/null
}

# Prints the number of entries of a JSON array file (empty if it is not an array).
json_length() {
  python3 -I -c 'import json,sys
d=json.load(open(sys.argv[1]))
print(len(d) if isinstance(d,list) else "")' "$1" 2>/dev/null
}

# Prints the profileId claim of an access token read from a file (empty if
# absent). The token itself is never printed. $1 = file holding the token.
token_profile_id() {
  python3 -I -c 'import base64,json,sys
t=open(sys.argv[1]).read().strip()
p=t.split(".")[1]
p+="="*(-len(p)%4)
v=json.loads(base64.urlsafe_b64decode(p)).get("profileId")
print("" if v is None else v)' "$1" 2>/dev/null
}

# Sends a request to the auth service, writes the body to a file and prints
# only the HTTP status. $1 = method, $2 = path, $3 = output file,
# $4 = JSON body or "" for none, $5 = access token or "" for none.
call() {
  local args=(-s --max-time 10 -o "$3" -w '%{http_code}' -X "$1")
  if [ -n "$4" ]; then
    args+=(-H 'Content-Type: application/json' -d "$4")
  fi
  if [ -n "$5" ]; then
    args+=(-H "Authorization: Bearer $5")
  fi
  curl "${args[@]}" "$AUTH_URL$2"
}

# Registers a user (region US) and logs in; the login body goes to $2.
# $1 = name prefix. Prints the HTTP status of the login (201 register is required first).
register_and_login() {
  local suffix name status
  suffix="$(date +%s)$RANDOM"
  name="$1$suffix"
  status="$(call POST /api/auth/register "$TMP_DIR/$1-register.json" \
    "{\"username\":\"$name\",\"email\":\"$name@example.test\",\"password\":\"$PASSWORD\",\"region\":\"US\"}" "")"
  if [ "$status" != "201" ]; then
    echo "register-$status"
    return
  fi
  echo "$name" > "$TMP_DIR/$1-name.txt"
  call POST /api/auth/login "$2" "{\"email\":\"$name@example.test\",\"password\":\"$PASSWORD\"}" ""
}

# AC-1 (static): V8__profile.sql exists, creates the profile table and
# inserts a profile for every existing user.
check_v8_file() {
  if [ ! -f "$MIGRATION" ]; then
    fail "AC-1 $MIGRATION exists"
    return
  fi
  pass "AC-1 $MIGRATION exists"
  if grep -Eiq 'CREATE TABLE `?profile`?' "$MIGRATION"; then
    pass "AC-1 V8__profile.sql creates the profile table"
  else
    fail "AC-1 V8__profile.sql creates the profile table"
  fi
  if grep -Eiq 'INSERT INTO `?profile`?' "$MIGRATION"; then
    pass "AC-1 V8__profile.sql inserts a profile for existing users"
  else
    fail "AC-1 V8__profile.sql inserts a profile for existing users"
  fi
}

# AC-1, AC-2, AC-5, AC-6, AC-7 (live): a fresh account has one profile and
# a login token with profileId; a second profile is 201; the next login has
# no profileId; select with the refresh token gives a token with the
# selected profileId; another account's token on these profiles is 403.
check_live_profiles() {
  local status account_id first_id second_id refresh access
  if [ "$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$AUTH_URL/actuator/health")" = "000" ]; then
    skip "live profiles: auth service not reachable at $AUTH_URL (start the stack)"
    return
  fi

  status="$(register_and_login prof "$TMP_DIR/login1.json")"
  if [ "$status" != "200" ]; then
    fail "live: register and login a fresh user (got $status)"
    return
  fi
  pass "live: register and login a fresh user"
  access="$(json_field "$TMP_DIR/login1.json" accessToken)"

  # AC-6: one profile, so the login token carries profileId.
  json_field "$TMP_DIR/login1.json" accessToken > "$TMP_DIR/token1.txt"
  first_id="$(token_profile_id "$TMP_DIR/token1.txt")"
  if printf '%s' "$first_id" | grep -Eq '^[0-9]+$'; then
    pass "AC-6 live: the login token with one profile has a numeric profileId"
  else
    fail "AC-6 live: the login token with one profile has a numeric profileId"
  fi

  # The account id comes from GET /api/users/me.
  status="$(call GET /api/users/me "$TMP_DIR/me.json" "" "$access")"
  account_id="$(json_field "$TMP_DIR/me.json" id)"
  if [ "$status" != "200" ] || [ -z "$account_id" ]; then
    fail "live: GET /api/users/me gives the account id (HTTP $status)"
    return
  fi

  # AC-1: the new account has exactly one profile.
  status="$(call GET "/api/v1/accounts/$account_id/profiles" "$TMP_DIR/list.json" "" "$access")"
  if [ "$status" = "200" ] && [ "$(json_length "$TMP_DIR/list.json")" = "1" ] \
     && grep -q '"avatarId":"avatar-1"' "$TMP_DIR/list.json"; then
    pass "AC-1 live: a new account lists one profile with avatar-1"
  else
    fail "AC-1 live: a new account lists one profile with avatar-1 (HTTP $status)"
  fi

  # AC-2: a second profile is created.
  status="$(call POST "/api/v1/accounts/$account_id/profiles" "$TMP_DIR/create.json" \
    '{"name":"Kid","avatarId":"avatar-3"}' "$access")"
  second_id="$(json_field "$TMP_DIR/create.json" profileId)"
  if [ "$status" = "201" ] && [ -n "$second_id" ]; then
    pass "AC-2 live: POST a second profile → 201"
  else
    fail "AC-2 live: POST a second profile → 201 (HTTP $status)"
    return
  fi

  # AC-6: with two profiles, a new login token has no profileId.
  call POST /api/auth/login "$TMP_DIR/login2.json" \
    "{\"email\":\"$(cat "$TMP_DIR/prof-name.txt")@example.test\",\"password\":\"$PASSWORD\"}" "" > /dev/null
  json_field "$TMP_DIR/login2.json" accessToken > "$TMP_DIR/token2.txt"
  if [ -s "$TMP_DIR/token2.txt" ] && [ -z "$(token_profile_id "$TMP_DIR/token2.txt")" ]; then
    pass "AC-6 live: with two profiles the login token has no profileId"
  else
    fail "AC-6 live: with two profiles the login token has no profileId"
  fi

  # AC-7: select the second profile with the new login's refresh token.
  refresh="$(json_field "$TMP_DIR/login2.json" refreshToken)"
  status="$(call POST "/api/v1/accounts/$account_id/profiles/$second_id/select" "$TMP_DIR/select.json" \
    "{\"refreshToken\":\"$refresh\"}" "$(cat "$TMP_DIR/token2.txt")")"
  json_field "$TMP_DIR/select.json" token > "$TMP_DIR/token3.txt"
  if [ "$status" = "200" ] && [ "$(token_profile_id "$TMP_DIR/token3.txt")" = "$second_id" ] \
     && [ -n "$(json_field "$TMP_DIR/select.json" expiresIn)" ]; then
    pass "AC-7 live: select → 200 with a token whose profileId is the selected profile"
  else
    fail "AC-7 live: select → 200 with a token whose profileId is the selected profile (HTTP $status)"
  fi

  # AC-5: another account's token on this account's profiles is 403.
  status="$(register_and_login other "$TMP_DIR/login-other.json")"
  if [ "$status" != "200" ]; then
    fail "live: register and login a second user (got $status)"
    return
  fi
  status="$(call GET "/api/v1/accounts/$account_id/profiles" "$TMP_DIR/forbidden.json" "" \
    "$(json_field "$TMP_DIR/login-other.json" accessToken)")"
  if [ "$status" = "403" ] && grep -q '"message":"This account belongs to another user"' "$TMP_DIR/forbidden.json"; then
    pass "AC-5 live: another account's token → 403 with the message"
  else
    fail "AC-5 live: another account's token → 403 with the message (HTTP $status)"
  fi
}

check_v8_file
check_live_profiles

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
