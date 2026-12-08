#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 27-performance-check (spec.md AC-1 to AC-5):
# tools/LoadCheck.java against four unreachable URLs (http://localhost:1)
# exits 1 with the plain "GameFlix is not reachable at ..." line and no
# stack trace, after the percentile self-test line, which comes first;
# the source file is one plain Java file (no package, only java.*
# imports, no "var", HttpClient and virtual threads, explains
# RATE_LIMIT_REGISTER_PER_IP); the saved run docs/evidence/load-check.txt
# has the self-test line and the five report lines, each ending PASS or
# MISS; docs/PERFORMANCE.md has one table row per threshold with a
# measured value and the same PASS or MISS as the evidence file.
# AC-4 is checked on the saved evidence, not on a live run (the live run
# needs the stack and takes minutes). AC-6 is scripts/verify.sh.
#
#   work/active/27-performance-check/acceptance.sh
#
# Needs bash, Java 21 or later and perl (for the time limit on the java
# run; macOS has no "timeout"). No stack and no network are needed.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

TOOL="tools/LoadCheck.java"
EVIDENCE="docs/evidence/load-check.txt"
REPORT="docs/PERFORMANCE.md"
UNREACHABLE="http://localhost:1"
SELF_TEST_LINE="Percentile self-test: the 95th percentile of 1 to 100 is 95. OK"
NOT_REACHABLE_LINE="GameFlix is not reachable at $UNREACHABLE"
# Seconds the unreachable run may take before it is stopped (it should take a few).
TIME_LIMIT=60

# The five thresholds: "name|threshold" as printed in the report lines.
TARGETS=(
  "catalog search|p95 < 300 ms"
  "plans list|p95 < 500 ms"
  "home page|p95 < 1200 ms"
  "play|p95 < 100 ms"
  "play|p99 < 250 ms"
)

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Turns "p95 < 300 ms" into an extended regex that also accepts "&lt;", any spacing,
# and no digit after the number (so "p95 < 100" does not match "p95 < 1000").
# threshold_core is the same without the "no digit after" part, for cutting it out of a row.
threshold_core() {
  printf '%s' "$1" | awk '{printf "%s[[:space:]]*(<|&lt;)[[:space:]]*%s", $1, $3}'
}
threshold_regex() {
  printf '%s([^0-9]|$)' "$(threshold_core "$1")"
}

# Prints the last PASS or MISS word on stdin's lines (one per line), nothing if none.
verdict_of() {
  grep -Eo '(^|[^A-Za-z])(PASS|MISS)([^A-Za-z]|$)' | grep -Eo 'PASS|MISS' | tail -n 1
}

# --- AC-1 and AC-2: the unreachable run -------------------------------------------------
RUN_OUT=""
RUN_CODE=0
run_unreachable() {
  # perl sets an alarm and then becomes java; the alarm stops java if it hangs (exit 142).
  RUN_OUT="$(perl -e 'alarm shift; exec @ARGV or exit 127' "$TIME_LIMIT" \
    java "$TOOL" "$UNREACHABLE" "$UNREACHABLE" "$UNREACHABLE" "$UNREACHABLE" 2>&1)"
  RUN_CODE=$?
}

check_unreachable() {
  run_unreachable
  if [ "$RUN_CODE" -eq 142 ]; then
    fail "AC-1: the unreachable run finishes within ${TIME_LIMIT}s (stopped by the time limit)"
  fi
  if [ "$RUN_CODE" -eq 1 ]; then
    pass "AC-1: the unreachable run exits 1"
  else
    fail "AC-1: the unreachable run exits 1 (got $RUN_CODE)"
  fi
  if printf '%s\n' "$RUN_OUT" | grep -Fxq -- "$NOT_REACHABLE_LINE"; then
    pass "AC-1: prints exactly \"$NOT_REACHABLE_LINE\""
  else
    fail "AC-1: prints exactly \"$NOT_REACHABLE_LINE\""
  fi
  if printf '%s\n' "$RUN_OUT" | grep -q 'Exception'; then
    fail "AC-1: no \"Exception\" in the output"
  else
    pass "AC-1: no \"Exception\" in the output"
  fi
  if printf '%s\n' "$RUN_OUT" | grep -q "^$(printf '\t')at "; then
    fail "AC-1: no stack trace line (tab + \"at \") in the output"
  else
    pass "AC-1: no stack trace line (tab + \"at \") in the output"
  fi
  # AC-2: the self-test line is the very first line.
  if [ "$(printf '%s\n' "$RUN_OUT" | head -n 1)" = "$SELF_TEST_LINE" ]; then
    pass "AC-2: the first line is \"$SELF_TEST_LINE\""
  else
    fail "AC-2: the first line is \"$SELF_TEST_LINE\" (got \"$(printf '%s\n' "$RUN_OUT" | head -n 1)\")"
  fi
}

# --- AC-3: the source file -------------------------------------------------------------
check_source() {
  if grep -Eq '^[[:space:]]*package[[:space:]]' "$TOOL"; then
    fail "AC-3: $TOOL declares no package"
  else
    pass "AC-3: $TOOL declares no package"
  fi
  local bad_imports
  bad_imports="$(grep -E '^[[:space:]]*import[[:space:]]' "$TOOL" \
    | grep -Ev '^[[:space:]]*import[[:space:]]+(static[[:space:]]+)?java\.')"
  if [ -z "$bad_imports" ]; then
    pass "AC-3: every import in $TOOL starts with java."
  else
    fail "AC-3: every import in $TOOL starts with java. (found: $(printf '%s' "$bad_imports" | tr '\n' ' '))"
  fi
  # "var" as a local declaration: "var name" at a statement start, after "(" or in a for loop.
  if grep -Eq '(^|[;({[:space:]])var[[:space:]]+[A-Za-z_][A-Za-z0-9_]*[[:space:]]*(=|:)' "$TOOL"; then
    fail "AC-3: $TOOL has no \"var\" local declaration"
  else
    pass "AC-3: $TOOL has no \"var\" local declaration"
  fi
  local needle
  for needle in RATE_LIMIT_REGISTER_PER_IP HttpClient newVirtualThreadPerTaskExecutor; do
    if grep -Fq -- "$needle" "$TOOL"; then
      pass "AC-3: $TOOL mentions $needle"
    else
      fail "AC-3: $TOOL mentions $needle"
    fi
  done
}

# --- AC-4: the saved evidence ----------------------------------------------------------
check_evidence() {
  if [ ! -f "$EVIDENCE" ]; then
    fail "AC-4: $EVIDENCE exists"
    return
  fi
  pass "AC-4: $EVIDENCE exists"
  if grep -Fxq -- "$SELF_TEST_LINE" "$EVIDENCE"; then
    pass "AC-4: $EVIDENCE has the self-test line"
  else
    fail "AC-4: $EVIDENCE has the self-test line"
  fi
  local count
  count="$(grep -Ec '(PASS|MISS)[[:space:]]*$' "$EVIDENCE")"
  if [ "$count" -eq 5 ]; then
    pass "AC-4: $EVIDENCE has exactly five lines ending PASS or MISS"
  else
    fail "AC-4: $EVIDENCE has exactly five lines ending PASS or MISS (found $count)"
  fi
  local entry name threshold regex matches
  for entry in "${TARGETS[@]}"; do
    name="${entry%%|*}"
    threshold="${entry#*|}"
    regex="$(threshold_regex "$threshold")"
    matches="$(grep -E '(PASS|MISS)[[:space:]]*$' "$EVIDENCE" | grep -Fi -- "$name" | grep -Ec -- "$regex")"
    if [ "$matches" -eq 1 ] && grep -Fq -- "$threshold" "$EVIDENCE"; then
      pass "AC-4: one report line for $name with \"$threshold\", ending PASS or MISS"
    else
      fail "AC-4: one report line for $name with \"$threshold\", ending PASS or MISS (found $matches)"
    fi
  done
}

# --- AC-5: PERFORMANCE.md matches the evidence ------------------------------------------
# The table rows of the "## Results" section only. Run 29 (D-111) added a second table with
# the new numbers beside these, so the whole file now has two rows per threshold (run 29,
# assumptions.md A-2).
results_rows() {
  awk '/^## /{ inside = ($0 == "## Results") ; next } inside' "$REPORT" | grep -E '^[[:space:]]*\|'
}

check_report() {
  if [ ! -f "$REPORT" ]; then
    fail "AC-5: $REPORT exists"
    return
  fi
  pass "AC-5: $REPORT exists"
  local rows
  rows="$(results_rows | grep -Ec '(^|[^A-Za-z])(PASS|MISS)([^A-Za-z]|$)')"
  if [ "$rows" -eq 5 ]; then
    pass "AC-5: $REPORT has five table rows with PASS or MISS"
  else
    fail "AC-5: $REPORT has five table rows with PASS or MISS (found $rows)"
  fi
  local entry threshold regex row rest doc_verdict ev_verdict n
  for entry in "${TARGETS[@]}"; do
    threshold="${entry#*|}"
    regex="$(threshold_regex "$threshold")"
    n="$(results_rows | grep -Ec -- "$regex")"
    if [ "$n" -ne 1 ]; then
      fail "AC-5: $REPORT has one table row for \"$threshold\" (found $n)"
      continue
    fi
    row="$(results_rows | grep -E -- "$regex")"
    # The measured value: a digit left after the threshold text is taken out of the row.
    rest="$(printf '%s\n' "$row" | sed -E "s/$(threshold_core "$threshold")//")"
    doc_verdict="$(printf '%s\n' "$row" | verdict_of)"
    if printf '%s\n' "$rest" | grep -q '[0-9]' && [ -n "$doc_verdict" ]; then
      pass "AC-5: the \"$threshold\" row has a measured value and $doc_verdict"
    else
      fail "AC-5: the \"$threshold\" row has a measured value and PASS or MISS"
    fi
    if [ ! -f "$EVIDENCE" ]; then
      fail "AC-5: the \"$threshold\" verdict matches $EVIDENCE (evidence missing)"
      continue
    fi
    ev_verdict="$(grep -E '(PASS|MISS)[[:space:]]*$' "$EVIDENCE" | grep -E -- "$regex" | verdict_of)"
    if [ -n "$doc_verdict" ] && [ "$doc_verdict" = "$ev_verdict" ]; then
      pass "AC-5: the \"$threshold\" verdict ($doc_verdict) matches $EVIDENCE"
    else
      fail "AC-5: the \"$threshold\" verdict matches $EVIDENCE (report: ${doc_verdict:-none}, evidence: ${ev_verdict:-none})"
    fi
  done
}

if ! command -v java >/dev/null 2>&1; then
  echo "FAIL java is not installed"
  exit 1
fi
if ! command -v perl >/dev/null 2>&1; then
  echo "FAIL perl is not installed"
  exit 1
fi

if [ -f "$TOOL" ]; then
  pass "contract: $TOOL exists"
  check_unreachable
  check_source
else
  fail "contract: $TOOL exists"
  fail "AC-1: the unreachable run (tool missing)"
  fail "AC-2: the self-test line comes first (tool missing)"
  fail "AC-3: the source file rules (tool missing)"
fi
check_evidence
check_report

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
