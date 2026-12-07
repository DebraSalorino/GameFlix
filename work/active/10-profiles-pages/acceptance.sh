#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 10-profiles-pages (spec.md AC-2, AC-3, AC-4,
# AC-6). The full rules are ProfilePagesTest, ProfilePagesWebTest and
# ProfileCheckTest; "scripts/verify.sh passes" is checked by verify.sh.
#
#   work/active/10-profiles-pages/acceptance.sh
#
# Static checks read the templates, flow-check.sh and the walkthrough.
# The live check needs the web frontend running (scripts/verify.sh starts
# the stack); WEB_BASE_URL overrides http://localhost:8081. If it does not
# answer at all, the live check prints SKIP, not PASS.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Nothing is written to the stack. SECURITY: .env is never read or printed.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

WEB_URL="${WEB_BASE_URL:-http://localhost:8081}"
TEMPLATES="web-frontend/src/main/resources/templates"

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# AC-2, AC-3, AC-6 (static): each new page template exists, has a <main>
# landmark and no JavaScript. $1 = template file name.
check_template() {
  local file="$TEMPLATES/$1"
  if [ ! -f "$file" ]; then
    fail "AC-6 $file exists"
    return
  fi
  pass "AC-6 $file exists"
  if grep -q '<main' "$file"; then
    pass "AC-6 $1 has a <main> landmark"
  else
    fail "AC-6 $1 has a <main> landmark"
  fi
  if grep -q '<script' "$file"; then
    fail "AC-6 $1 has no <script"
  else
    pass "AC-6 $1 has no <script"
  fi
}

# AC-4 (static): the shared fragments define the eight avatar colours
# (checked through the last one, .avatar-8) and the "Switch profile" link.
check_fragments() {
  local file="$TEMPLATES/fragments.html"
  if grep -q '\.avatar-8' "$file"; then
    pass "AC-4 fragments.html defines .avatar-8"
  else
    fail "AC-4 fragments.html defines .avatar-8"
  fi
  if grep -q 'Switch profile' "$file"; then
    pass "AC-4 fragments.html has the Switch profile link"
  else
    fail "AC-4 fragments.html has the Switch profile link"
  fi
}

# AC-6 (static): flow-check.sh exercises the picker.
check_flow_check() {
  if grep -q '/profiles' scripts/flow-check.sh; then
    pass "AC-6 scripts/flow-check.sh visits /profiles"
  else
    fail "AC-6 scripts/flow-check.sh visits /profiles"
  fi
}

# Records (conventions): the walkthrough for this feature exists.
check_walkthrough() {
  if [ -f docs/walkthroughs/profiles-pages.md ]; then
    pass "docs/walkthroughs/profiles-pages.md exists"
  else
    fail "docs/walkthroughs/profiles-pages.md exists"
  fi
}

# AC-2 (live): the picker without the sign-in cookie redirects to /login.
check_live_picker_needs_login() {
  local headers status location
  headers="$(curl -s --max-time 10 -o /dev/null -D - "$WEB_URL/profiles" 2>/dev/null)"
  status="$(printf '%s' "$headers" | head -n 1 | awk '{print $2}')"
  if [ -z "$status" ]; then
    skip "AC-2 live: web frontend not reachable at $WEB_URL (start the stack)"
    return
  fi
  location="$(printf '%s' "$headers" | grep -i '^location:' | tr -d '\r' | awk '{print $2}')"
  if [ "$status" = "302" ] && printf '%s' "$location" | grep -Eq '/login$'; then
    pass "AC-2 live: GET /profiles without a cookie → 302 to /login"
  else
    fail "AC-2 live: GET /profiles without a cookie → 302 to /login (got $status ${location:-no Location})"
  fi
}

check_template profiles.html
check_template account-profiles.html
check_template profile-delete.html
check_fragments
check_flow_check
check_walkthrough
check_live_picker_needs_login

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
