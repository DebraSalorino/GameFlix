#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 07-password-and-consent that the JUnit tests
# cannot make (spec.md AC-4, AC-6, AC-7, AC-8 static parts, plus a live
# password-change check against the running stack). AC-1, AC-2 and AC-5
# are AccountSettingsServiceTest and RefreshTokenServiceRevokeAllTest;
# AC-2 to AC-5 are also AuthApiTests; AC-6 is AccountSettingsPagesTest.
#
#   work/active/07-password-and-consent/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live check registers one throwaway user (unique name) on the running
# auth service; nothing else is written. SECURITY: tokens, passwords and
# .env values are never printed; response bodies that hold tokens stay in
# temp files that are deleted on exit.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

AUTH_URL="http://localhost:8080"
MIGRATION="auth-service/src/main/resources/db/migration/V7__marketing_consent.sql"
TEMPLATES="web-frontend/src/main/resources/templates"
FLOW_CHECK="scripts/flow-check.sh"
WRONG_CURRENT_BODY='{"message":"Current password is incorrect"}'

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

# Sends a JSON body to the auth service, writes the response body to a file
# and prints only the HTTP status. $1 = method, $2 = path, $3 = JSON body,
# $4 = output file, $5 = access token (optional; sent as a Bearer header).
send_json() {
  if [ -n "${5:-}" ]; then
    curl -s --max-time 10 -X "$1" -o "$4" -w '%{http_code}' \
      -H 'Content-Type: application/json' -H "Authorization: Bearer $5" -d "$3" "$AUTH_URL$2"
  else
    curl -s --max-time 10 -X "$1" -o "$4" -w '%{http_code}' \
      -H 'Content-Type: application/json' -d "$3" "$AUTH_URL$2"
  fi
}

# AC-8 (static): V7__marketing_consent.sql exists and adds the three consent
# columns of SPEC-R2 section 4.1.
check_v7_file() {
  if [ ! -f "$MIGRATION" ]; then
    fail "AC-8 $MIGRATION exists"
    return
  fi
  pass "AC-8 $MIGRATION exists"
  local column
  for column in marketing_consent_at marketing_consent_policy_version marketing_consent_withdrawn_at; do
    if grep -q "$column" "$MIGRATION"; then
      pass "AC-8 V7__marketing_consent.sql mentions $column"
    else
      fail "AC-8 V7__marketing_consent.sql mentions $column"
    fi
  done
}

# AC-6 (static): register.html has the marketingConsent checkbox with its
# label, and the checkbox is not ticked by default (consent must be opt-in).
check_register_template() {
  local file="$TEMPLATES/register.html"
  if [ ! -f "$file" ]; then
    fail "AC-6 $file exists"
    return
  fi
  if grep -q 'name="marketingConsent"' "$file"; then
    pass "AC-6 register.html has an input named marketingConsent"
  else
    fail "AC-6 register.html has an input named marketingConsent"
  fi
  if grep -q 'Send me GameFlix news and offers' "$file"; then
    pass "AC-6 register.html has the label \"Send me GameFlix news and offers\""
  else
    fail "AC-6 register.html has the label \"Send me GameFlix news and offers\""
  fi
  # The <input ...> tag that names marketingConsent, joined onto one line in
  # case its attributes span several lines; it must not carry "checked".
  local tag
  tag="$(tr '\n' ' ' < "$file" | grep -o '<input[^>]*name="marketingConsent"[^>]*>')"
  if [ -n "$tag" ] && ! printf '%s' "$tag" | grep -Eq '(^|[[:space:]:])checked([[:space:]=>/]|$)'; then
    pass "AC-6 the marketingConsent checkbox is not checked by default"
  else
    fail "AC-6 the marketingConsent checkbox is not checked by default"
  fi
}

# AC-6 (static): account.html has the Security and Privacy sections.
check_account_template() {
  local file="$TEMPLATES/account.html"
  local word
  for word in Security Privacy; do
    if grep -q "$word" "$file" 2>/dev/null; then
      pass "AC-6 account.html has a \"$word\" section"
    else
      fail "AC-6 account.html has a \"$word\" section"
    fi
  done
}

# AC-7 (static): flow-check.sh toggles consent and changes the password.
check_flow_check() {
  if grep -q 'marketing-consent' "$FLOW_CHECK" 2>/dev/null; then
    pass "AC-7 flow-check.sh mentions marketing-consent"
  else
    fail "AC-7 flow-check.sh mentions marketing-consent"
  fi
  if grep -q '/account/password' "$FLOW_CHECK" 2>/dev/null; then
    pass "AC-7 flow-check.sh mentions /account/password"
  else
    fail "AC-7 flow-check.sh mentions /account/password"
  fi
}

# AC-8 (live): the auth schema's Flyway history has version 7 applied
# successfully. SKIP if mysql is down.
check_v7_applied() {
  if ! sql 'SELECT 1' | grep -q 1; then
    skip "AC-8 live: mysql container not reachable (start the stack)"
    return
  fi
  if [ "$(sql 'SELECT success FROM auth.flyway_schema_history WHERE version="7"')" = "1" ]; then
    pass "AC-8 auth: flyway version 7 applied"
  else
    fail "AC-8 auth: flyway version 7 applied"
  fi
}

# AC-4, AC-2, AC-3 (live): a fresh user registers with marketingConsent true
# and the response says so; a wrong current password is 400 with the exact
# body; the right one is 204; then the old password is 401 and the new 200.
check_live_password_change() {
  local suffix username email old_password new_password status token
  if [ "$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$AUTH_URL/actuator/health")" = "000" ]; then
    skip "live password change: auth service not reachable (start the stack)"
    return
  fi

  suffix="$(date +%s)$RANDOM"
  username="consent$suffix"
  email="consent$suffix@example.test"
  old_password="correct-horse-battery-1"
  new_password="new-horse-battery-22"

  # Register with consent ticked (the body holds no secret, but stays in a file anyway).
  status="$(send_json POST /api/auth/register \
    "{\"username\":\"$username\",\"email\":\"$email\",\"password\":\"$old_password\",\"marketingConsent\":true}" \
    "$TMP_DIR/register.json")"
  if [ "$status" != "201" ]; then
    fail "AC-4 live: register with marketingConsent true (HTTP $status)"
    return
  fi
  if grep -q '"marketingConsent":true' "$TMP_DIR/register.json"; then
    pass "AC-4 live: register response has \"marketingConsent\":true"
  else
    fail "AC-4 live: register response has \"marketingConsent\":true"
  fi

  # Login: the body holds tokens, so it stays in a temp file.
  status="$(send_json POST /api/auth/login \
    "{\"email\":\"$email\",\"password\":\"$old_password\"}" "$TMP_DIR/login.json")"
  token="$(json_field "$TMP_DIR/login.json" accessToken)"
  if [ "$status" != "200" ] || [ -z "$token" ]; then
    fail "live password change: could not sign in the test user (HTTP $status)"
    return
  fi

  # Wrong current password: 400 with exactly the message (it holds no secret, so it may be compared).
  status="$(send_json PUT /api/v1/users/me/password \
    "{\"currentPassword\":\"wrong-password-123\",\"newPassword\":\"$new_password\"}" \
    "$TMP_DIR/wrong.json" "$token")"
  if [ "$status" = "400" ] && [ "$(cat "$TMP_DIR/wrong.json")" = "$WRONG_CURRENT_BODY" ]; then
    pass "AC-2 live: wrong current password → 400 $WRONG_CURRENT_BODY"
  else
    fail "AC-2 live: wrong current password → 400 $WRONG_CURRENT_BODY (got HTTP $status)"
  fi

  # Right current password: 204.
  status="$(send_json PUT /api/v1/users/me/password \
    "{\"currentPassword\":\"$old_password\",\"newPassword\":\"$new_password\"}" \
    "$TMP_DIR/change.json" "$token")"
  if [ "$status" = "204" ]; then
    pass "AC-1 live: right current password → 204"
  else
    fail "AC-1 live: right current password → 204 (got HTTP $status)"
  fi

  # The old password no longer signs in.
  status="$(send_json POST /api/auth/login \
    "{\"email\":\"$email\",\"password\":\"$old_password\"}" "$TMP_DIR/login-old.json")"
  if [ "$status" = "401" ]; then
    pass "AC-3 live: the old password → 401"
  else
    fail "AC-3 live: the old password → 401 (got HTTP $status)"
  fi

  # The new one does.
  status="$(send_json POST /api/auth/login \
    "{\"email\":\"$email\",\"password\":\"$new_password\"}" "$TMP_DIR/login-new.json")"
  if [ "$status" = "200" ]; then
    pass "AC-3 live: the new password → 200"
  else
    fail "AC-3 live: the new password → 200 (got HTTP $status)"
  fi
}

check_v7_file
check_register_template
check_account_template
check_flow_check
check_v7_applied
check_live_password_change

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
