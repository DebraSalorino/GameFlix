#!/usr/bin/env bash
# =====================================================================
# Accessibility gate (run 26-accessibility-gate, docs/SPEC-R2.md 9.2;
# REQ-USA-001, 007).
#
# Reads the JSON files the axe command-line scanner saves (one per page)
# and decides whether the pages are good enough to pass CI:
#   - any violation with impact "critical" or "serious" -> exit 1, and
#     each is printed as "<rule id> (<impact>) on <page path>"
#   - only "moderate" or "minor" ones -> exit 0, and they are listed
#
#   scripts/a11y-gate.sh a11y-results/*.json
#
# Fails closed: a missing file, a file that is not JSON, or a file with
# no scan results exits 1, because a scan that produced nothing proved
# nothing. No arguments exits 2 (usage). Uses only bash and jq.
# Only public pages are scanned (D-77); see docs/walkthroughs/accessibility-gate.md.
# =====================================================================
set -uo pipefail

if [ "$#" -eq 0 ]; then
  echo "Usage: scripts/a11y-gate.sh <axe JSON file>..."
  exit 2
fi

# jq program: one line per violation, "<impact><TAB><rule id> (<impact>) on <path>".
# The path is the scanned URL without "http(s)://host:port"; the home page becomes "/".
LINES_PROGRAM='
  .[] as $result
  | ($result.url | sub("^https?://[^/]+"; "") | if . == "" then "/" else . end) as $path
  | $result.violations[]
  | "\(.impact)\t\(.id) (\(.impact)) on \($path)"'

BLOCKING=""
LESSER=""
for file in "$@"; do
  # Fail closed on a file that is missing, is not JSON, holds no results, or holds a result
  # without the "url" text and "violations" list every real axe result has (run 26 review).
  if [ ! -f "$file" ]; then
    echo "FAIL: $file does not exist"
    exit 1
  fi
  if ! jq -e 'type == "array" and length > 0
      and all(.[]; type == "object" and (.url | type) == "string" and (.violations | type) == "array")' "$file" > /dev/null 2>&1; then
    echo "FAIL: $file is not an axe result list (invalid JSON, no results, or a result without url and violations)"
    exit 1
  fi

  # Sort each violation into blocking (critical, serious) or lesser. axe writes impacts in lower
  # case; anything else (moderate, minor, or an unexpected or missing impact) is listed only.
  while IFS=$'\t' read -r impact line; do
    if [ "$impact" = "critical" ] || [ "$impact" = "serious" ]; then
      BLOCKING="${BLOCKING}${line}"$'\n'
    else
      LESSER="${LESSER}${line}"$'\n'
    fi
  done < <(jq -r "$LINES_PROGRAM" "$file")
done

if [ -n "$LESSER" ]; then
  echo "Not blocking (listed only):"
  printf '%s' "$LESSER"
fi

if [ -n "$BLOCKING" ]; then
  echo "Blocking (critical or serious):"
  printf '%s' "$BLOCKING"
  echo "FAIL: accessibility gate found critical or serious violations"
  exit 1
fi

echo "PASS: no critical or serious violations in $# file(s)"
exit 0
