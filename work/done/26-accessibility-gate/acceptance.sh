#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 26-accessibility-gate (spec.md AC-1 to AC-4,
# AC-7, AC-8): scripts/a11y-gate.sh on the two committed fixtures
# (docs/evidence/a11y/serious-fixture.json exits 1 and names both
# blocking rules on "/"; moderate-fixture.json exits 0 and lists its
# findings on "/plans"); the gate's usage and fail-closed cases (no
# argument is 2; a missing file, invalid JSON or "[]" is 1);
# .github/workflows/ci.yml parses as YAML, has the job "accessibility"
# naming the five public pages, the pinned axe CLI and the gate, leaves
# the "build" job equal to main's, pins every action to a 40-character
# hash with a release comment and keeps "permissions: contents: read";
# flow-check.sh runs the gate on both fixtures; docs/STATUS.md asks
# Debra to check the accessibility job on GitHub Actions.
# AC-5 is the local scan (evidence in docs/evidence/a11y/), AC-6 the web
# test LoginPageWebTest, AC-9 scripts/verify.sh.
#
#   work/active/26-accessibility-gate/acceptance.sh
#
# Needs bash, jq and git. The YAML is read with Ruby's YAML library, or
# Python's PyYAML, or yq, whichever is present; with none, the YAML
# checks print SKIP. No stack and no network are needed.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# Temporary bad input files are made with mktemp and removed on exit.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

GATE="scripts/a11y-gate.sh"
SERIOUS="docs/evidence/a11y/serious-fixture.json"
MODERATE="docs/evidence/a11y/moderate-fixture.json"
CI_FILE=".github/workflows/ci.yml"
FLOW_CHECK="scripts/flow-check.sh"
STATUS_FILE="docs/STATUS.md"

PASSED=0
FAILED=0
SKIPPED=0

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Runs the gate with the given arguments; leaves its output in $GATE_OUT and exit code in $GATE_CODE.
GATE_OUT=""
GATE_CODE=0
run_gate() {
  GATE_OUT="$("./$GATE" "$@" 2>&1)"
  GATE_CODE=$?
}

# Prints a YAML file as JSON on stdout, using the first YAML reader found. $1 file.
# Returns 3 when no reader exists, 1 when the file does not parse.
yaml_to_json() {
  if command -v ruby >/dev/null 2>&1 && ruby -ryaml -e '' >/dev/null 2>&1; then
    ruby -ryaml -rjson -e 'puts JSON.generate(YAML.safe_load(File.read(ARGV[0]), aliases: true))' "$1" 2>/dev/null
    return $?
  fi
  if command -v python3 >/dev/null 2>&1 && python3 -c 'import yaml' >/dev/null 2>&1; then
    python3 -c 'import json,sys,yaml
print(json.dumps(yaml.safe_load(open(sys.argv[1])), default=str))' "$1" 2>/dev/null
    return $?
  fi
  if command -v yq >/dev/null 2>&1; then
    yq -o=json '.' "$1" 2>/dev/null
    return $?
  fi
  return 3
}

# AC-1 to AC-3 need the gate script; without it every gate check fails.
check_gate_exists() {
  if [ -f "$GATE" ] && [ -x "$GATE" ]; then
    pass "contract: $GATE exists and is executable"
    return 0
  fi
  fail "contract: $GATE exists and is executable"
  return 1
}

# The fixtures themselves (spec.md contract): one result each, on the right page, with the right impacts.
check_fixtures() {
  if jq -e 'length == 1 and .[0].url == "http://localhost:8081/"
      and ([.[0].violations[] | "\(.id) \(.impact)"] | sort == ["color-contrast serious", "image-alt critical"])' \
      "$SERIOUS" >/dev/null 2>&1; then
    pass "contract: $SERIOUS is one result for / with image-alt (critical) and color-contrast (serious)"
  else
    fail "contract: $SERIOUS is one result for / with image-alt (critical) and color-contrast (serious)"
  fi
  if jq -e 'length == 1 and .[0].url == "http://localhost:8081/plans"
      and (.[0].violations | length > 0)
      and ([.[0].violations[].impact] | all(. == "moderate" or . == "minor"))
      and ([.[0].violations[].impact] | index("moderate") != null)
      and ([.[0].violations[].impact] | index("minor") != null)' \
      "$MODERATE" >/dev/null 2>&1; then
    pass "contract: $MODERATE is one result for /plans with only moderate and minor violations"
  else
    fail "contract: $MODERATE is one result for /plans with only moderate and minor violations"
  fi
}

# AC-1: the serious fixture blocks, naming both rules and the page.
check_serious_fixture() {
  run_gate "$SERIOUS"
  if [ "$GATE_CODE" -eq 1 ]; then
    pass "AC-1: gate on $SERIOUS exits 1"
  else
    fail "AC-1: gate on $SERIOUS exits 1 (got $GATE_CODE)"
  fi
  local line
  for line in "image-alt (critical) on /" "color-contrast (serious) on /"; do
    if printf '%s\n' "$GATE_OUT" | grep -Fq -- "$line"; then
      pass "AC-1: gate on $SERIOUS prints \"$line\""
    else
      fail "AC-1: gate on $SERIOUS prints \"$line\""
    fi
  done
  if printf '%s\n' "$GATE_OUT" | grep -q 'Blocking'; then
    pass "AC-1: gate on $SERIOUS prints a \"Blocking\" heading"
  else
    fail "AC-1: gate on $SERIOUS prints a \"Blocking\" heading"
  fi
}

# AC-2: the moderate fixture passes, still listing each finding with its page.
check_moderate_fixture() {
  run_gate "$MODERATE"
  if [ "$GATE_CODE" -eq 0 ]; then
    pass "AC-2: gate on $MODERATE exits 0"
  else
    fail "AC-2: gate on $MODERATE exits 0 (got $GATE_CODE)"
  fi
  local id impact line
  while IFS=' ' read -r id impact; do
    line="$id ($impact) on /plans"
    if printf '%s\n' "$GATE_OUT" | grep -Fq -- "$line"; then
      pass "AC-2: gate on $MODERATE lists \"$line\""
    else
      fail "AC-2: gate on $MODERATE lists \"$line\""
    fi
  done < <(jq -r '.[0].violations[] | "\(.id) \(.impact)"' "$MODERATE")
  if printf '%s\n' "$GATE_OUT" | grep -q 'Not blocking (listed only)'; then
    pass "AC-2: gate on $MODERATE prints the \"Not blocking (listed only)\" heading"
  else
    fail "AC-2: gate on $MODERATE prints the \"Not blocking (listed only)\" heading"
  fi
  if printf '%s\n' "$GATE_OUT" | grep -q 'no critical or serious violations'; then
    pass "AC-2: gate on $MODERATE says \"no critical or serious violations\""
  else
    fail "AC-2: gate on $MODERATE says \"no critical or serious violations\""
  fi
  # Both files together: one blocking violation anywhere blocks the whole scan.
  run_gate "$MODERATE" "$SERIOUS"
  if [ "$GATE_CODE" -eq 1 ]; then
    pass "AC-1/AC-2: gate on both fixtures together exits 1"
  else
    fail "AC-1/AC-2: gate on both fixtures together exits 1 (got $GATE_CODE)"
  fi
}

# AC-3: usage error and the fail-closed cases.
check_bad_input() {
  local invalid empty
  run_gate
  if [ "$GATE_CODE" -eq 2 ]; then
    pass "AC-3: gate with no arguments exits 2"
  else
    fail "AC-3: gate with no arguments exits 2 (got $GATE_CODE)"
  fi

  run_gate "$TMP_DIR/no-such-file.json"
  if [ "$GATE_CODE" -eq 1 ]; then
    pass "AC-3: gate on a missing file exits 1"
  else
    fail "AC-3: gate on a missing file exits 1 (got $GATE_CODE)"
  fi

  invalid="$(mktemp "$TMP_DIR/invalid.XXXXXX")"
  printf '[{"url": "http://localhost:8081/", "violations": [' > "$invalid"
  run_gate "$invalid"
  if [ "$GATE_CODE" -eq 1 ]; then
    pass "AC-3: gate on invalid JSON exits 1"
  else
    fail "AC-3: gate on invalid JSON exits 1 (got $GATE_CODE)"
  fi
  rm -f "$invalid"

  empty="$(mktemp "$TMP_DIR/empty.XXXXXX")"
  printf '[]\n' > "$empty"
  run_gate "$empty"
  if [ "$GATE_CODE" -eq 1 ]; then
    pass "AC-3: gate on [] (no results) exits 1"
  else
    fail "AC-3: gate on [] (no results) exits 1 (got $GATE_CODE)"
  fi
  rm -f "$empty"

  # Review fix (should-fix 1): results without "url" and "violations" fail closed too, even when
  # another result in the same file holds a serious violation.
  local shape bad
  for shape in '[{}]' '[1]' '[{"url":"http://localhost:8081/","violations":null}]' \
      '[{"violations":[{"id":"image-alt","impact":"critical","nodes":[]}]}]'; do
    bad="$(mktemp "$TMP_DIR/shape.XXXXXX")"
    printf '%s\n' "$shape" > "$bad"
    run_gate "$bad"
    if [ "$GATE_CODE" -eq 1 ]; then
      pass "AC-3: gate on $shape exits 1"
    else
      fail "AC-3: gate on $shape exits 1 (got $GATE_CODE)"
    fi
    rm -f "$bad"
  done
}

# AC-4: the workflow file, parsed.
check_workflow() {
  local current main_json code job page text checkout_pin java_pin upload_pin
  current="$TMP_DIR/ci-current.json"
  main_json="$TMP_DIR/ci-main.json"

  yaml_to_json "$CI_FILE" > "$current"
  code=$?
  if [ "$code" -eq 3 ]; then
    skip "AC-4: no YAML reader (ruby, PyYAML or yq); workflow checks not run"
    return
  fi
  if [ "$code" -ne 0 ] || ! jq -e 'type == "object"' "$current" >/dev/null 2>&1; then
    fail "AC-4: $CI_FILE parses as YAML"
    return
  fi
  pass "AC-4: $CI_FILE parses as YAML"

  # Top-level least privilege stays.
  if jq -e '.permissions == {"contents": "read"}' "$current" >/dev/null; then
    pass "AC-4: top-level permissions is exactly contents: read"
  else
    fail "AC-4: top-level permissions is exactly contents: read"
  fi

  # The build matrix job is the same as on main.
  if git show "main:$CI_FILE" > "$TMP_DIR/ci-main.yml" 2>/dev/null \
      && yaml_to_json "$TMP_DIR/ci-main.yml" > "$main_json"; then
    if [ "$(jq -S '.jobs.build' "$current")" = "$(jq -S '.jobs.build' "$main_json")" ] \
        && jq -e '.jobs.build != null' "$current" >/dev/null; then
      pass "AC-4: jobs.build is unchanged from main"
    else
      fail "AC-4: jobs.build is unchanged from main"
    fi
  else
    fail "AC-4: read $CI_FILE from main to compare jobs.build"
  fi

  # The new job exists.
  if ! jq -e '.jobs.accessibility | type == "object"' "$current" >/dev/null; then
    fail "AC-4: job accessibility exists"
    return
  fi
  pass "AC-4: job accessibility exists"
  job="$(jq -c '.jobs.accessibility' "$current")"
  text="$(jq -r '.jobs.accessibility | .. | strings' "$current")"

  if jq -e '."runs-on" == "ubuntu-latest"' <<<"$job" >/dev/null; then
    pass "AC-4: accessibility runs-on ubuntu-latest"
  else
    fail "AC-4: accessibility runs-on ubuntu-latest"
  fi

  # The five public pages (D-77); "/" is checked as the base URL with or without a slash.
  for page in /login /register /plans /games/1; do
    if printf '%s\n' "$text" | grep -Fq -- "$page"; then
      pass "AC-4: accessibility names the page $page"
    else
      fail "AC-4: accessibility names the page $page"
    fi
  done
  if printf '%s\n' "$text" | grep -Eq 'localhost:8081(/|[[:space:]"'"'"']|$)|(^|[[:space:]"'"'"'])/([[:space:]"'"'"']|$)'; then
    pass "AC-4: accessibility names the page /"
  else
    fail "AC-4: accessibility names the page /"
  fi

  # The required steps and tools, by the text they must contain.
  for needle in '@axe-core/cli@4.14.1' 'scripts/a11y-gate.sh' 'make-env.sh' 'build-jars.sh' '--wait' \
      'docker compose up' 'CHROMEWEBDRIVER' 'a11y-results'; do
    if printf '%s\n' "$text" | grep -Fq -- "$needle"; then
      pass "AC-4: accessibility mentions $needle"
    else
      fail "AC-4: accessibility mentions $needle"
    fi
  done

  # Checkout, Java 21 and upload-artifact use the same pinned hashes as the build job.
  checkout_pin="$(jq -r '[.jobs.build.steps[].uses // empty | select(startswith("actions/checkout@"))][0]' "$current")"
  java_pin="$(jq -r '[.jobs.build.steps[].uses // empty | select(startswith("actions/setup-java@"))][0]' "$current")"
  upload_pin="$(jq -r '[.jobs.build.steps[].uses // empty | select(startswith("actions/upload-artifact@"))][0]' "$current")"
  for pin in "$checkout_pin" "$java_pin" "$upload_pin"; do
    if jq -e --arg pin "$pin" '[.steps[].uses // empty] | index($pin) != null' <<<"$job" >/dev/null; then
      pass "AC-4: accessibility uses $pin"
    else
      fail "AC-4: accessibility uses $pin"
    fi
  done
  if jq -e '[.steps[] | select((.uses // "") | startswith("actions/setup-java@")) | .with["java-version"] | tostring] | index("21") != null' \
      <<<"$job" >/dev/null; then
    pass "AC-4: accessibility sets up Java 21"
  else
    fail "AC-4: accessibility sets up Java 21"
  fi

  # No new action: every action the new job uses is one the build job already uses.
  if jq -e --slurpfile all "$current" \
      '([.steps[].uses // empty] - [$all[0].jobs.build.steps[].uses // empty]) | length == 0' \
      <<<"$job" >/dev/null; then
    pass "AC-4: accessibility adds no action the build job does not already use"
  else
    fail "AC-4: accessibility adds no action the build job does not already use"
  fi

  # The results are uploaded as accessibility-results, even when the gate fails.
  if jq -e '[.steps[] | select((.uses // "") | startswith("actions/upload-artifact@"))
        | select(.with.name == "accessibility-results" and ((.if // "") | test("always\\(\\)")))] | length > 0' \
      <<<"$job" >/dev/null; then
    pass "AC-4: accessibility uploads artifact accessibility-results with if: always()"
  else
    fail "AC-4: accessibility uploads artifact accessibility-results with if: always()"
  fi
}

# AC-4 (text, not parsed): every uses: line is pinned to a full hash with its release in a comment.
check_pins() {
  local total bad
  total="$(grep -Ec '^[[:space:]]*(-[[:space:]]+)?uses:' "$CI_FILE")"
  bad="$(grep -E '^[[:space:]]*(-[[:space:]]+)?uses:' "$CI_FILE" \
    | grep -Ev '^[[:space:]]*(-[[:space:]]+)?uses:[[:space:]]+[^[:space:]@]+@[0-9a-f]{40}[[:space:]]+#[[:space:]]*v[0-9]')"
  if [ "$total" -gt 0 ] && [ -z "$bad" ]; then
    pass "AC-4: all $total uses: lines are pinned to a 40-hex hash with a # v... comment"
  else
    fail "AC-4: every uses: line is pinned to a 40-hex hash with a # v... comment (unpinned: ${bad:-none found})"
  fi
}

# AC-7: flow-check.sh runs the gate on both fixtures.
check_flow_check() {
  if grep -q 'a11y-gate.sh' "$FLOW_CHECK" \
      && grep -q 'serious-fixture.json' "$FLOW_CHECK" \
      && grep -q 'moderate-fixture.json' "$FLOW_CHECK"; then
    pass "AC-7: $FLOW_CHECK runs a11y-gate.sh on serious-fixture.json and moderate-fixture.json"
  else
    fail "AC-7: $FLOW_CHECK runs a11y-gate.sh on serious-fixture.json and moderate-fixture.json"
  fi
}

# AC-8: STATUS.md asks Debra to check the accessibility job on GitHub Actions.
check_status() {
  if grep -i 'accessibility' "$STATUS_FILE" | grep -qi 'github actions'; then
    pass "AC-8: $STATUS_FILE asks to check the accessibility job on GitHub Actions"
  else
    fail "AC-8: $STATUS_FILE asks to check the accessibility job on GitHub Actions"
  fi
}

if ! command -v jq >/dev/null 2>&1; then
  echo "FAIL jq is not installed"
  exit 1
fi

check_fixtures
if check_gate_exists; then
  check_serious_fixture
  check_moderate_fixture
  check_bad_input
else
  fail "AC-1: gate on $SERIOUS (script missing)"
  fail "AC-2: gate on $MODERATE (script missing)"
  fail "AC-3: gate usage and fail-closed cases (script missing)"
fi
check_workflow
check_pins
check_flow_check
check_status

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
