#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 30-design-foundation (spec.md AC-1, AC-2,
# AC-6, AC-7).
#   AC-1  scripts/flow-check.sh is unchanged except for added checks:
#         every expect_* line of main's flow-check.sh is still there.
#         (The rest of AC-1 is scripts/verify.sh itself.)
#   AC-2  the CDN host cdn.jsdelivr.net appears nowhere under templates/
#         (the full reference scan is NoOutsideRequestsTest).
#   AC-6  docs/evidence/a11y/30-design-foundation/ holds run 26's axe
#         JSON, one file per public page (axe_.json, axe_login.json,
#         axe_register.json, axe_plans.json, axe_games_1.json), and
#         scripts/a11y-gate.sh passes on them (no critical or serious
#         violation). Without npx and without the JSON: SKIP.
#   AC-7  scripts/screenshots.sh exists and is executable; with PATH
#         stripped and CHROME_APP pointing nowhere it prints "Chrome not
#         found", exits 0 and writes nothing under docs/evidence/;
#         docs/evidence/screens/30-design-foundation/ holds the five
#         1440-wide PNGs, or (only when Chrome is not on this Mac) a
#         file with the "Chrome not found" line.
# AC-3, AC-4, AC-5 and AC-8 are web-frontend tests (NoOutsideRequestsTest,
# TopBarWebTest).
#
#   work/active/30-design-foundation/acceptance.sh
#
# Needs bash, git, grep, find and cmp; jq for the gate (SKIP without it);
# sips (macOS) for the PNG width (SKIP without it). Never starts or stops
# the Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

RUN="30-design-foundation"
FLOW_CHECK="scripts/flow-check.sh"
TEMPLATES="web-frontend/src/main/resources/templates"
GATE="scripts/a11y-gate.sh"
A11Y_DIR="docs/evidence/a11y/$RUN"
SCREENSHOTS="scripts/screenshots.sh"
SCREENS_DIR="docs/evidence/screens/$RUN"
CHROME_MAC="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# The five public pages: "axe file name|page path" (run 26's names: the path with / turned into _).
A11Y_PAGES=(
  "axe_.json|/"
  "axe_login.json|/login"
  "axe_register.json|/register"
  "axe_plans.json|/plans"
  "axe_games_1.json|/games/1"
)
SCREEN_FILES=(home.png game-1.png plans.png login.png register.png)

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# --- AC-1: the flow check keeps every check it had -----------------------------------------
check_flow_unchanged() {
  if ! git cat-file -e "main:$FLOW_CHECK" 2>/dev/null; then
    fail "AC-1: $FLOW_CHECK exists on main"
    return
  fi
  # Every line of main's flow-check that starts (after spaces) with expect_, spaces trimmed.
  local old_lines current missing line count
  old_lines="$(git show "main:$FLOW_CHECK" | grep -E '^[[:space:]]*expect_' | sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//')"
  current="$(sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//' "$FLOW_CHECK")"
  count="$(printf '%s\n' "$old_lines" | grep -c .)"
  missing=0
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    # A here-string, not a pipe: with pipefail, grep -q stopping early made printf fail with
    # SIGPIPE and a present line count as missing (assumptions.md A-4).
    if ! grep -Fxq -- "$line" <<< "$current"; then
      echo "      missing: $line"
      missing=$((missing + 1))
    fi
  done <<< "$old_lines"
  if [ "$missing" -eq 0 ]; then
    pass "AC-1: all $count expect_* lines of main's $FLOW_CHECK are still in it"
  else
    fail "AC-1: all $count expect_* lines of main's $FLOW_CHECK are still in it ($missing missing)"
  fi
}

# --- AC-2: no CDN under templates/ ---------------------------------------------------------
check_no_cdn() {
  local hits
  hits="$(grep -rl 'cdn.jsdelivr.net' "$TEMPLATES" 2>/dev/null)"
  if [ -z "$hits" ]; then
    pass "AC-2: cdn.jsdelivr.net appears nowhere under $TEMPLATES"
  else
    fail "AC-2: cdn.jsdelivr.net appears nowhere under $TEMPLATES (found in: $(printf '%s' "$hits" | tr '\n' ' '))"
  fi
}

# --- AC-6: the axe scan of the five public pages -------------------------------------------
check_a11y() {
  local have_json=0 entry file path
  for entry in "${A11Y_PAGES[@]}"; do
    file="$A11Y_DIR/${entry%%|*}"
    [ -f "$file" ] && have_json=1
  done
  if [ "$have_json" -eq 0 ]; then
    if command -v npx >/dev/null 2>&1; then
      fail "AC-6: $A11Y_DIR holds the axe JSON of the five public pages (npx is available, none found)"
    else
      skip "AC-6: npx is not available and $A11Y_DIR has no axe JSON"
    fi
    return
  fi
  local files=() all=1
  for entry in "${A11Y_PAGES[@]}"; do
    file="$A11Y_DIR/${entry%%|*}"
    path="${entry#*|}"
    if [ ! -s "$file" ]; then
      fail "AC-6: $file exists (scan of $path)"
      all=0
      continue
    fi
    files+=("$file")
    if ! command -v jq >/dev/null 2>&1; then
      continue
    fi
    # The scan must be of the right page on the local site, not of something else.
    if jq -e --arg path "$path" 'any(.[]; (.url | sub("^https?://[^/]+"; "") | if . == "" then "/" else . end) == $path)' \
        "$file" >/dev/null 2>&1; then
      pass "AC-6: $file is a scan of $path"
    else
      fail "AC-6: $file is a scan of $path"
      all=0
    fi
  done
  if ! command -v jq >/dev/null 2>&1; then
    skip "AC-6: jq is not installed, so $GATE cannot be run"
    return
  fi
  if [ "${#files[@]}" -eq 0 ]; then
    return
  fi
  local output
  output="$("$GATE" "${files[@]}" 2>&1)"
  if [ $? -eq 0 ] && [ "$all" -eq 1 ]; then
    pass "AC-6: $GATE finds no critical or serious violation in the five scans"
  else
    printf '%s\n' "$output" | sed 's/^/      /'
    fail "AC-6: $GATE finds no critical or serious violation in the five scans"
  fi
}

# --- AC-7: the screenshot script -----------------------------------------------------------
check_screenshots_script() {
  if [ ! -f "$SCREENSHOTS" ]; then
    fail "AC-7: $SCREENSHOTS exists"
    fail "AC-7: $SCREENSHOTS without Chrome (script missing)"
    return
  fi
  pass "AC-7: $SCREENSHOTS exists"
  if [ -x "$SCREENSHOTS" ]; then
    pass "AC-7: $SCREENSHOTS is executable"
  else
    fail "AC-7: $SCREENSHOTS is executable"
    return
  fi
  # Run it as if Chrome were missing, into a scratch slug; nothing may appear under docs/evidence.
  local before after output status scratch="scratch-test"
  before="$(find docs/evidence | LC_ALL=C sort)"
  output="$(PATH=/usr/bin:/bin CHROME_APP=/nonexistent "$SCREENSHOTS" "$scratch" 2>&1)"
  status=$?
  after="$(find docs/evidence | LC_ALL=C sort)"
  if [ "$status" -eq 0 ]; then
    pass "AC-7: without Chrome $SCREENSHOTS exits 0"
  else
    fail "AC-7: without Chrome $SCREENSHOTS exits 0 (exit $status)"
  fi
  if grep -Fq 'Chrome not found' <<< "$output"; then
    pass "AC-7: without Chrome $SCREENSHOTS prints \"Chrome not found\""
  else
    fail "AC-7: without Chrome $SCREENSHOTS prints \"Chrome not found\" (printed: $(printf '%s' "$output" | head -n 3 | tr '\n' ' '))"
  fi
  if [ "$before" = "$after" ]; then
    pass "AC-7: without Chrome $SCREENSHOTS writes nothing under docs/evidence/"
  else
    fail "AC-7: without Chrome $SCREENSHOTS writes nothing under docs/evidence/ (new: $(diff <(printf '%s\n' "$before") <(printf '%s\n' "$after") | grep '^>' | tr '\n' ' '))"
  fi
}

# Succeeds when the file is a PNG (its first eight bytes are the PNG signature).
is_png() {
  [ "$(head -c 8 "$1" | od -An -tx1 | tr -d ' \n')" = "89504e470d0a1a0a" ]
}

check_screens_evidence() {
  if [ ! -d "$SCREENS_DIR" ]; then
    fail "AC-7: $SCREENS_DIR exists"
    return
  fi
  local name file pngs=0
  for name in "${SCREEN_FILES[@]}"; do
    file="$SCREENS_DIR/$name"
    if [ -s "$file" ] && is_png "$file"; then
      pngs=$((pngs + 1))
    fi
  done
  if [ "$pngs" -eq "${#SCREEN_FILES[@]}" ]; then
    pass "AC-7: $SCREENS_DIR holds the five screenshots as PNG files"
    if command -v sips >/dev/null 2>&1; then
      local width bad=""
      for name in "${SCREEN_FILES[@]}"; do
        width="$(sips -g pixelWidth "$SCREENS_DIR/$name" 2>/dev/null | awk '/pixelWidth/ {print $2}')"
        [ "$width" = "1440" ] || bad="$bad $name=${width:-?}"
      done
      if [ -z "$bad" ]; then
        pass "AC-7: every screenshot is 1440 pixels wide"
      else
        fail "AC-7: every screenshot is 1440 pixels wide (got:$bad)"
      fi
    else
      skip "AC-7: sips is not available to check the screenshot width"
    fi
    return
  fi
  # No screenshots: only acceptable when Chrome really is missing, and the line is recorded.
  if grep -rlq 'Chrome not found' "$SCREENS_DIR" 2>/dev/null; then
    if [ -x "$CHROME_MAC" ] || command -v google-chrome >/dev/null 2>&1 || command -v chromium >/dev/null 2>&1; then
      fail "AC-7: $SCREENS_DIR says \"Chrome not found\" but Chrome is installed here; take the screenshots"
    else
      pass "AC-7: $SCREENS_DIR records \"Chrome not found\" (Chrome is not installed)"
    fi
  else
    fail "AC-7: $SCREENS_DIR holds the five PNGs (found $pngs) or the \"Chrome not found\" line"
  fi
}

check_flow_unchanged
check_no_cdn
check_a11y
check_screenshots_script
check_screens_evidence

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
