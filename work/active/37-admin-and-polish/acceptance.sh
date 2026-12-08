#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 37-admin-and-polish (spec.md AC-1 static
# part, AC-2 as a grep, AC-7, AC-8, and a live check of /login).
#   AC-1  every expect_* line of main's scripts/flow-check.sh is still
#         in it (spaces trimmed). The rest of AC-1 is scripts/verify.sh.
#   AC-2  no template (sub-folders included) has a style attribute.
#         The full AC-2 (hex colours too) and AC-3 are the JUnit test
#         TemplateConsistencyTest.
#   AC-7  docs/evidence/screens/37-admin-and-polish/{home,game-1,plans,
#         login,register}.png are not empty;
#         docs/evidence/a11y/37-admin-and-polish/gate-result.txt says PASS.
#   AC-8  CHANGELOG.md has a "## 2.1.0" heading that no longer says
#         "in progress"; README.md has a heading with "How it looks" and
#         names docs/design/DESIGN.md and scripts/import-covers.sh;
#         docs/AI_DISCLOSURE.md names ChatGPT; docs/KNOWN_LIMITATIONS.md
#         names axe and generated covers; docs/STATUS.md's section
#         "For Debra to check in a browser" names /admin/audit and /login.
#   Live (SKIP when the web frontend does not answer):
#         /login has an element with the class gf-panel.
# AC-4 to AC-6 are JUnit tests (web-frontend AuditLogMergerGroupTest,
# AdminAuditGroupingWebTest, AdminDesignWebTest).
#
#   work/active/37-admin-and-polish/acceptance.sh
#
# Needs bash, git, grep, sed, awk and curl. Never starts or stops the
# Compose stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

FLOW_CHECK="scripts/flow-check.sh"
TEMPLATE_DIR="web-frontend/src/main/resources/templates"
SCREEN_DIR="docs/evidence/screens/37-admin-and-polish"
SCREENSHOTS="home game-1 plans login register"
GATE_RESULT="docs/evidence/a11y/37-admin-and-polish/gate-result.txt"
CHANGELOG="CHANGELOG.md"
README="README.md"
AI_DISCLOSURE="docs/AI_DISCLOSURE.md"
LIMITATIONS="docs/KNOWN_LIMITATIONS.md"
STATUS_FILE="docs/STATUS.md"
STATUS_HEADING="For Debra to check in a browser"
STATUS_PAGES="/admin/audit /login"
WEB_URL="${WEB_BASE_URL:-http://localhost:8081}"

PASSED=0
FAILED=0
SKIPPED=0

# One temporary folder for the pages fetched in the live part, removed on exit.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR:?}"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# PASS when the file exists and holds a line matching the extended pattern (case ignored when
# the fourth argument is "-i"), FAIL otherwise.
expect_file_matches() {
  local name="$1" file="$2" pattern="$3" flags="${4:-}"
  if [ ! -f "$file" ]; then
    fail "$name ($file is missing)"
    return
  fi
  if grep -Eq $flags -- "$pattern" "$file"; then
    pass "$name"
  else
    fail "$name"
  fi
}

# --- AC-1: the flow check keeps every check it had ---------------------------------------
check_flow_unchanged() {
  if ! git cat-file -e "main:$FLOW_CHECK" 2>/dev/null; then
    fail "AC-1: $FLOW_CHECK exists on main"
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

# --- AC-2: no style attribute in any template --------------------------------------------
check_no_inline_style() {
  # A style attribute: " style=" after a space or tab (th:style does not match). -r reads the
  # admin sub-folder too; -l lists each file once.
  local files
  files="$(grep -rlE --include='*.html' '[[:space:]]style="' "$TEMPLATE_DIR")"
  if [ -z "$files" ]; then
    pass "AC-2: no template under $TEMPLATE_DIR has a style attribute"
  else
    while IFS= read -r file; do
      echo "      style attribute in: $file"
    done <<< "$files"
    fail "AC-2: no template under $TEMPLATE_DIR has a style attribute ($(grep -c . <<< "$files") files do)"
  fi
}

# --- AC-7: the screenshots and the accessibility gate ------------------------------------
check_evidence() {
  local name file
  for name in $SCREENSHOTS; do
    file="$SCREEN_DIR/$name.png"
    if [ -s "$file" ]; then
      pass "AC-7: $file exists and is not empty"
    else
      fail "AC-7: $file exists and is not empty"
    fi
  done
  if [ ! -f "$GATE_RESULT" ]; then
    fail "AC-7: $GATE_RESULT exists"
  elif grep -Fq 'PASS' "$GATE_RESULT"; then
    pass "AC-7: $GATE_RESULT says PASS"
  else
    fail "AC-7: $GATE_RESULT says PASS"
  fi
}

# --- AC-8: the documents -----------------------------------------------------------------
check_documents() {
  # CHANGELOG headings look like "## 2.1.0 (in progress: ...)" or "## 2.0.1 (2026-12-07)".
  expect_file_matches "AC-8: $CHANGELOG has a \"## 2.1.0\" heading" "$CHANGELOG" '^## 2\.1\.0([[:space:]]|$)'
  if [ -f "$CHANGELOG" ] && grep -Eq '^## 2\.1\.0([[:space:]]|$)' "$CHANGELOG" \
      && ! grep -E '^## 2\.1\.0([[:space:]]|$)' "$CHANGELOG" | grep -Fiq 'in progress'; then
    pass "AC-8: the $CHANGELOG 2.1.0 heading no longer says \"in progress\" (spec: \"2.1.0 complete\")"
  else
    fail "AC-8: the $CHANGELOG 2.1.0 heading no longer says \"in progress\" (spec: \"2.1.0 complete\")"
  fi

  expect_file_matches "AC-8: $README has a heading with \"How it looks\"" "$README" '^#+[[:space:]].*How it looks'
  expect_file_matches "AC-8: $README names docs/design/DESIGN.md" "$README" 'docs/design/DESIGN\.md'
  expect_file_matches "AC-8: $README names scripts/import-covers.sh" "$README" 'scripts/import-covers\.sh'

  expect_file_matches "AC-8: $AI_DISCLOSURE names ChatGPT" "$AI_DISCLOSURE" 'ChatGPT'

  expect_file_matches "AC-8: $LIMITATIONS names axe" "$LIMITATIONS" '\baxe\b' -i
  expect_file_matches "AC-8: $LIMITATIONS names generated covers" "$LIMITATIONS" 'generated (cover|art)' -i
}

# --- AC-8: STATUS.md lists the pages for Debra's browser check ---------------------------
check_status() {
  if [ ! -f "$STATUS_FILE" ]; then
    fail "AC-8: $STATUS_FILE exists"
    return
  fi
  # The section: from a heading line (#...) holding the heading text up to the next heading
  # of the same or a higher level, so pages named elsewhere in the file do not count.
  local section page
  section="$(awk -v wanted="$STATUS_HEADING" '
    /^#+[[:space:]]/ {
      level = index($0, " ") - 1
      if (inside && level <= start_level) { inside = 0 }
      if (!inside && index($0, wanted) > 0) { inside = 1; start_level = level; next }
    }
    inside { print }
  ' "$STATUS_FILE")"
  if [ -z "$section" ]; then
    fail "AC-8: $STATUS_FILE has a heading \"$STATUS_HEADING\" with text under it"
    return
  fi
  pass "AC-8: $STATUS_FILE has a heading \"$STATUS_HEADING\" with text under it"
  for page in $STATUS_PAGES; do
    # The path followed by something other than more path ("/login" must not be satisfied by
    # "/login-help" or "/login/x" alone).
    if grep -Eq -- "${page}([^/a-z-]|\$)" <<< "$section"; then
      pass "AC-8: \"$STATUS_HEADING\" names $page"
    else
      fail "AC-8: \"$STATUS_HEADING\" names $page"
    fi
  done
}

# --- Live: the running web frontend, signed out ------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$WEB_URL/"; then
    skip "live: the web frontend does not answer at $WEB_URL (stack down)"
    return
  fi
  curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/login" > "$TMP_DIR/login.html"
  # An element whose class list holds the word gf-panel (not gf-panel-head and the like).
  if grep -Eq 'class="([^"]*[[:space:]])?gf-panel([[:space:]][^"]*)?"' "$TMP_DIR/login.html"; then
    pass "live: /login has a gf-panel"
  else
    fail "live: /login has a gf-panel"
  fi
}

check_flow_unchanged
check_no_inline_style
check_evidence
check_documents
check_status
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
