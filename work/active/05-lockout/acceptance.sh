#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 05-lockout that the JUnit tests cannot make
# (spec.md AC-10, plus a live end-to-end lockout check against the
# running stack). AC-1 to AC-8 are LockoutTest; AC-9 is AuthApiTests.
#
#   work/active/05-lockout/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live end-to-end check registers two throwaway users (unique names)
# on the running auth service; nothing else is written. Tokens and .env
# values are never printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="http://localhost:8080"
MIGRATION="auth-service/src/main/resources/db/migration/V3__lockout.sql"
PROPS="auth-service/src/main/resources/application.properties"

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

# AC-10 (static): V3__lockout.sql exists and adds the three lockout columns.
check_v3_file() {
  if [ ! -f "$MIGRATION" ]; then
    fail "AC-10 $MIGRATION exists"
    return
  fi
  pass "AC-10 $MIGRATION exists"
  local column
  for column in failed_login_count failed_login_window_start locked_until; do
    if grep -q "$column" "$MIGRATION"; then
      pass "AC-10 V3__lockout.sql mentions $column"
    else
      fail "AC-10 V3__lockout.sql mentions $column"
    fi
  done
}

# AC-10 (static): each lockout property has the spec's value and the line
# directly above it is a comment. $1 = key, $2 = expected value.
check_property() {
  local key="$1" value="$2" line_no previous
  line_no="$(grep -n "^$key=$value\$" "$PROPS" | head -1 | cut -d: -f1)"
  if [ -z "$line_no" ]; then
    fail "AC-10 $key=$value in application.properties"
    return
  fi
  pass "AC-10 $key=$value in application.properties"
  if [ "$line_no" -gt 1 ]; then
    previous="$(sed -n "$((line_no - 1))p" "$PROPS")"
  else
    previous=""
  fi
  if printf '%s' "$previous" | grep -q '^#'; then
    pass "AC-10 $key is directly preceded by a comment"
  else
    fail "AC-10 $key is directly preceded by a comment"
  fi
}

# AC-10 (live): the auth schema's Flyway history has version 3 applied
# successfully, and users has the locked_until column. SKIP if mysql is down.
check_v3_applied() {
  if ! sql 'SELECT 1' | grep -q 1; then
    skip "AC-10 live: mysql container not reachable (start the stack)"
    return
  fi
  if [ "$(sql 'SELECT success FROM auth.flyway_schema_history WHERE version="3"')" = "1" ]; then
    pass "AC-10 auth: flyway version 3 applied"
  else
    fail "AC-10 auth: flyway version 3 applied"
  fi
  if sql 'SHOW COLUMNS FROM auth.users LIKE "locked_until"' | grep -q 'locked_until'; then
    pass "AC-10 auth.users has locked_until"
  else
    fail "AC-10 auth.users has locked_until"
  fi
}

# Sends POST /api/auth/login and prints "<status> <body>". Only used for
# refusals, so the body never holds a token. $1 = email, $2 = password.
login_status_and_body() {
  local body_file status
  body_file="$(mktemp)"
  status="$(curl -s --max-time 10 -o "$body_file" -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    -d "{\"email\":\"$1\",\"password\":\"$2\"}" "$AUTH_URL/api/auth/login")"
  printf '%s %s' "$status" "$(cat "$body_file")"
  rm -f "$body_file"
}

# Sends POST /api/auth/login and prints only the HTTP status (the body, which
# may hold a token, is discarded). $1 = email, $2 = password.
login_status_only() {
  curl -s --max-time 10 -o /dev/null -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    -d "{\"email\":\"$1\",\"password\":\"$2\"}" "$AUTH_URL/api/auth/login"
}

# Registers a user and prints only the HTTP status. $1 = username, $2 = email,
# $3 = password.
register_status() {
  curl -s --max-time 10 -o /dev/null -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    -d "{\"username\":\"$1\",\"email\":\"$2\",\"password\":\"$3\"}" "$AUTH_URL/api/auth/register"
}

# Live end-to-end (Behavior 2, D-69): a fresh user is locked by 10 wrong
# passwords and then refused with the exact generic 401 even with the right
# password; a second fresh user still logs in normally (200).
check_live_lockout() {
  local suffix user_a user_b email_a email_b password attempt status result all_401
  if [ "$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$AUTH_URL/actuator/health")" = "000" ]; then
    skip "live lockout: auth service not reachable (start the stack)"
    return
  fi

  suffix="$(date +%s)$RANDOM"
  user_a="lockA$suffix"
  user_b="lockB$suffix"
  email_a="locka$suffix@example.test"
  email_b="lockb$suffix@example.test"
  password="correct-horse-battery"

  if [ "$(register_status "$user_a" "$email_a" "$password")" != "201" ] \
     || [ "$(register_status "$user_b" "$email_b" "$password")" != "201" ]; then
    fail "live lockout: could not register the two test users"
    return
  fi

  # Ten wrong passwords: each must be 401.
  all_401="yes"
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    status="$(login_status_only "$email_a" "wrong-password-123")"
    if [ "$status" != "401" ]; then
      all_401="no"
      echo "  wrong attempt $attempt answered HTTP $status"
    fi
  done
  if [ "$all_401" = "yes" ]; then
    pass "live lockout: 10 wrong passwords each answered 401"
  else
    fail "live lockout: 10 wrong passwords each answered 401"
  fi

  # The right password while locked: 401 with exactly the generic body. If it
  # wrongly succeeds, the body (a token) is not printed.
  result="$(login_status_and_body "$email_a" "$password")"
  if [ "$result" = '401 {"message":"Invalid email or password"}' ]; then
    pass "live lockout: right password after the lock → 401 generic body"
  else
    fail "live lockout: right password after the lock → 401 generic body (got HTTP ${result%% *})"
  fi

  # A different, unlocked account is not affected.
  status="$(login_status_only "$email_b" "$password")"
  if [ "$status" = "200" ]; then
    pass "live lockout: a fresh second user logs in (200)"
  else
    fail "live lockout: a fresh second user logs in (200) (got HTTP $status)"
  fi
}

check_v3_file
check_property "gameflix.lockout.max-failures" "10"
check_property "gameflix.lockout.window-minutes" "15"
check_property "gameflix.lockout.minutes" "30"
check_v3_applied
check_live_lockout

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
