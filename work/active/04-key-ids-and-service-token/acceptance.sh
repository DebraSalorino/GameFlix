#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 04-key-ids-and-service-token that the JUnit
# tests cannot make (spec.md AC-8, AC-9, AC-10). AC-1 to AC-7 are JUnit tests.
#
#   work/active/04-key-ids-and-service-token/acceptance.sh
#
# Live checks need the Compose stack running (scripts/verify.sh starts it).
# A live check whose service does not answer at all prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# The live check registers one throwaway user; it never prints a token or .env.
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

# AC-8 (static): a property is set in a file, and the line just above it is a # comment.
# $1 = properties file, $2 = property name.
check_commented_property() {
  local file="$1" name="$2" previous
  if [ ! -f "$file" ]; then
    fail "AC-8 $file exists"
    return
  fi
  # awk prints the line before the first line that starts with "name=".
  previous="$(awk -v key="$name=" 'index($0, key) == 1 { print prev; found = 1; exit } { prev = $0 }' "$file")"
  if ! grep -q "^$name=" "$file"; then
    fail "AC-8 $file sets $name"
  elif printf '%s' "$previous" | grep -q '^[[:space:]]*#'; then
    pass "AC-8 $file sets $name with a comment above it"
  else
    fail "AC-8 $file sets $name with a comment above it"
  fi
}

# AC-8 (static): the jobs properties exist, commented, in Auth and Subscription.
check_jobs_properties() {
  local svc
  for svc in auth-service subscription-service; do
    check_commented_property "$svc/src/main/resources/application.properties" "gameflix.jobs.enabled"
    check_commented_property "$svc/src/main/resources/application.properties" "gameflix.jobs.interval-seconds"
  done
}

# AC-8 (static): each SchedulingConfig.java switches scheduling on only behind gameflix.jobs.enabled.
check_scheduling_config() {
  local svc file word
  for svc in auth-service subscription-service; do
    file="$(find "$svc/src/main/java" -name SchedulingConfig.java 2>/dev/null | head -1)"
    if [ -z "$file" ]; then
      fail "AC-8 $svc has SchedulingConfig.java"
      continue
    fi
    for word in '@EnableScheduling' '@ConditionalOnProperty' '"gameflix.jobs.enabled"'; do
      if grep -q "$word" "$file"; then
        pass "AC-8 $svc SchedulingConfig has $word"
      else
        fail "AC-8 $svc SchedulingConfig has $word"
      fi
    done
  done
}

# AC-8 (static): the Auth test profile turns the jobs off.
check_auth_test_profile() {
  if grep -q '^gameflix.jobs.enabled=false' auth-service/src/test/resources/application-test.properties; then
    pass "AC-8 auth test profile sets gameflix.jobs.enabled=false"
  else
    fail "AC-8 auth test profile sets gameflix.jobs.enabled=false"
  fi
}

# AC-9 (static): the three new variables appear in the env template, Compose and make-env.sh.
# Only names are searched for; no value is printed.
check_env_variables() {
  local file name
  for file in .env.example compose.yaml scripts/make-env.sh; do
    for name in JWT_KEY_ID JWT_PREVIOUS_SECRET JWT_PREVIOUS_KEY_ID; do
      if [ -f "$file" ] && grep -q "$name" "$file"; then
        pass "AC-9 $file mentions $name"
      else
        fail "AC-9 $file mentions $name"
      fi
    done
  done
}

# AC-9 (static): the runbook exists and has the rotation section.
check_runbook() {
  if [ -f docs/RUNBOOK.md ] && grep -q 'Rotating the signing key' docs/RUNBOOK.md; then
    pass "AC-9 docs/RUNBOOK.md has \"Rotating the signing key\""
  else
    fail "AC-9 docs/RUNBOOK.md has \"Rotating the signing key\""
  fi
}

# Decodes one base64url segment (no padding) to text on stdout.
base64url_decode() {
  local data="$1" remainder
  data="$(printf '%s' "$data" | tr '_-' '/+')"
  remainder=$(( ${#data} % 4 ))
  if [ "$remainder" -eq 2 ]; then data="$data=="; fi
  if [ "$remainder" -eq 3 ]; then data="$data="; fi
  printf '%s' "$data" | base64 -d 2>/dev/null || printf '%s' "$data" | base64 -D 2>/dev/null
}

# Prints only the HTTP status code of a GET with a Bearer token. $1 = URL, $2 = token.
# Only the status code is printed; the token itself is never written to the output.
status_with_token() {
  curl -s -o /dev/null -w '%{http_code}' --max-time 10 \
    -H "Authorization: Bearer $2" "$1"
}

# AC-10 (live): a fresh login token has kid k1 and still works on Catalog and Subscription.
check_live_token() {
  local stamp username email password body token header status
  if ! curl -s -o /dev/null --max-time 10 http://localhost:8080/actuator/health; then
    skip "AC-10 auth service on :8080 not reachable (start the stack)"
    return
  fi

  # A unique throwaway account, so the check can run again without a 409.
  stamp="$(date +%s)$RANDOM"
  username="acc04_$stamp"
  email="acc04_$stamp@example.test"
  password="correct-horse-battery"

  status="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 -H 'Content-Type: application/json' \
    -d "{\"username\":\"$username\",\"email\":\"$email\",\"password\":\"$password\",\"region\":\"US\"}" \
    http://localhost:8080/api/auth/register)"
  if [ "$status" != "201" ] && [ "$status" != "200" ]; then
    fail "AC-10 register a fresh user (got HTTP $status)"
    return
  fi

  # Log in and pull accessToken out of the JSON with sed (no jq needed). Never echoed.
  body="$(curl -s --max-time 10 -H 'Content-Type: application/json' \
    -d "{\"email\":\"$email\",\"password\":\"$password\"}" \
    http://localhost:8080/api/auth/login)"
  token="$(printf '%s' "$body" | sed -n 's/.*"accessToken"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')"
  if [ -z "$token" ]; then
    fail "AC-10 login returns an accessToken"
    return
  fi
  pass "AC-10 login returns an accessToken"

  # The header is the first dot-separated segment; it holds alg and kid, nothing secret.
  header="$(base64url_decode "${token%%.*}")"
  if printf '%s' "$header" | tr -d ' ' | grep -q '"kid":"k1"'; then
    pass "AC-10 token header has \"kid\":\"k1\""
  else
    fail "AC-10 token header has \"kid\":\"k1\""
  fi

  # Catalog: an authenticated read must be 200 (not 401).
  status="$(status_with_token http://localhost:8082/api/v1/games/1/access-rules "$token")"
  if [ "$status" = "000" ]; then
    skip "AC-10 catalog on :8082 not reachable"
  elif [ "$status" = "200" ]; then
    pass "AC-10 catalog accepts the token (200)"
  else
    fail "AC-10 catalog accepts the token (expected 200, got $status)"
  fi

  # Subscription: a new user has no subscription, so 404 means the token was accepted.
  status="$(status_with_token http://localhost:8083/api/v1/subscriptions/current "$token")"
  if [ "$status" = "000" ]; then
    skip "AC-10 subscription on :8083 not reachable"
  elif [ "$status" = "404" ]; then
    pass "AC-10 subscription accepts the token (404, no subscription)"
  else
    fail "AC-10 subscription accepts the token (expected 404, got $status)"
  fi
}

check_jobs_properties
check_scheduling_config
check_auth_test_profile
check_env_variables
check_runbook
check_live_token

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
