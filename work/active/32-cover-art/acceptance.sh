#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 32-cover-art (spec.md AC-4, AC-5, AC-6, AC-8).
#   AC-4  scripts/import-covers.sh, run with COVERS_OUT set to a temporary
#         folder on a temporary fixture folder holding:
#           ember-wastes-run.png       a copy of one real original
#           ember-wastes-run-wide.png  the same image turned 90 degrees
#           not-a-game.png             the same image under an unknown name
#           notes.png                  a text file
#         reports Imported: 2, not-a-game.png under unknown names,
#         notes.png under not images, and 99 of 100 games without a
#         cover; writes a 600 x 800 and a 1600 x 900 JPEG; a second run
#         reports Skipped as unchanged: 2; a missing folder prints one
#         line and exits 0.
#   AC-5  docs/evidence/run-32-cover-art.txt holds the import report and
#         sips sizes 600 x 800; every committed static/covers/*.jpg is
#         under 200 KB (at least one exists) and 600 x 800.
#   AC-6  nothing under cover-originals/ is tracked; .gitignore lists
#         cover-originals/; docs/AI_DISCLOSURE.md has a "Cover art"
#         section naming ChatGPT and docs/design/gameflix-games.csv.
#   AC-8  scripts/flow-check.sh checks /covers/generated/ and
#         /covers/ember-wastes-run.jpg and keeps every expect_* line of
#         main's copy. Live (SKIP when the web frontend does not answer):
#         both cover URLs answer 200 with the right Content-Type, and
#         the catalog page contains /covers/, and every /covers/ src on
#         it is a generated SVG or a file in static/covers/.
# AC-1 is scripts/verify.sh itself; AC-2, AC-3 and AC-7 are web-frontend
# tests (CoverResolverTest, CoverControllerTest, CoverImagesWebTest).
#
#   work/active/32-cover-art/acceptance.sh
#
# Needs bash, git, grep, sed, curl and macOS sips (AC-4 is SKIPPED
# without sips). Never writes to static/covers/ or cover-originals/ (the
# import goes to a temporary folder), never starts or stops the Compose
# stack and never reads .env.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

IMPORT="scripts/import-covers.sh"
FLOW_CHECK="scripts/flow-check.sh"
EVIDENCE="docs/evidence/run-32-cover-art.txt"
DISCLOSURE="docs/AI_DISCLOSURE.md"
COVERS="web-frontend/src/main/resources/static/covers"
ORIGINALS="cover-originals"
# The 8 x 6 test JPEG, used to make a stand-in original when cover-originals/ is not on this machine.
TEST_FIXTURE="web-frontend/src/test/resources/static/covers/fixture-cover.jpg"
WEB_URL="${WEB_BASE_URL:-http://localhost:8081}"
MAX_COVER_BYTES=204800

PASSED=0
FAILED=0
SKIPPED=0

# One temporary folder for the fixtures and the import's output, removed on exit.
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR:?}"' EXIT

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Prints "<width>x<height>" of an image as sips reads it, or nothing when it cannot.
image_size() {
  local info width height
  info="$(sips -g pixelWidth -g pixelHeight "$1" 2>/dev/null)"
  width="$(sed -nE 's/^[[:space:]]*pixelWidth:[[:space:]]*([0-9]+).*/\1/p' <<< "$info")"
  height="$(sed -nE 's/^[[:space:]]*pixelHeight:[[:space:]]*([0-9]+).*/\1/p' <<< "$info")"
  if [ -n "$width" ] && [ -n "$height" ]; then
    echo "${width}x${height}"
  fi
}

# Prints the format sips reads for an image (jpeg, png, ...), or nothing when it cannot.
image_format() {
  sips -g format "$1" 2>/dev/null | sed -nE 's/^[[:space:]]*format:[[:space:]]*([a-z0-9]+).*/\1/p'
}

# PASS when the report has a line that matches the extended regular expression.
expect_report_line() {
  local name="$1" report="$2" pattern="$3"
  if grep -Eq -- "$pattern" <<< "$report"; then
    pass "$name"
  else
    fail "$name (no line matching /$pattern/)"
  fi
}

# PASS when an output image exists as a JPEG of the expected size.
expect_jpeg() {
  local name="$1" file="$2" size="$3" actual format
  if [ ! -f "$file" ]; then
    fail "$name: $file was written"
    return
  fi
  actual="$(image_size "$file")"
  format="$(image_format "$file")"
  if [ "$actual" = "$size" ] && [ "$format" = "jpeg" ]; then
    pass "$name: JPEG $actual"
  else
    fail "$name: expected JPEG $size, got ${format:-unreadable} ${actual:-unknown size}"
  fi
}

# --- AC-4: the import script on a fixture folder ---------------------------------------------
check_import() {
  if [ ! -f "$IMPORT" ]; then
    fail "AC-4: $IMPORT exists"
    return
  fi
  if [ -x "$IMPORT" ]; then
    pass "AC-4: $IMPORT is executable"
  else
    fail "AC-4: $IMPORT is executable"
  fi
  if ! command -v sips >/dev/null 2>&1; then
    skip "AC-4: sips is not installed (macOS only), the import was not run"
    return
  fi

  # The fixture folder: a real original if this machine has one, else the test JPEG blown up to
  # the size ChatGPT delivers (1024 x 1536 PNG).
  local fixtures="$TMP_DIR/fixtures" out="$TMP_DIR/out" original="$TMP_DIR/original.png"
  mkdir -p "$fixtures" "$out"
  if [ -f "$ORIGINALS/ember-wastes-run.png" ]; then
    cp "$ORIGINALS/ember-wastes-run.png" "$original"
  else
    sips -s format png -z 1536 1024 "$TEST_FIXTURE" --out "$original" >/dev/null 2>&1
  fi
  cp "$original" "$fixtures/ember-wastes-run.png"
  sips -r 90 "$original" --out "$fixtures/ember-wastes-run-wide.png" >/dev/null 2>&1
  cp "$original" "$fixtures/not-a-game.png"
  echo "These are notes, not a picture." > "$fixtures/notes.png"

  # First run: two files are imported, one name is unknown, one file is not an image.
  local report code
  report="$(COVERS_OUT="$out" bash "$IMPORT" "$fixtures" 2>&1)"
  code=$?
  echo "      first run report:"
  sed 's/^/        /' <<< "$report"
  if [ "$code" -eq 0 ]; then
    pass "AC-4: first run exits 0"
  else
    fail "AC-4: first run exits 0 (got $code)"
  fi
  expect_report_line "AC-4: report says Imported: 2" "$report" '^Imported: 2$'
  expect_report_line "AC-4: report lists not-a-game.png under Unknown names" "$report" '^Unknown names: .*not-a-game\.png'
  expect_report_line "AC-4: report lists notes.png under Not images" "$report" '^Not images: .*notes\.png'
  expect_report_line "AC-4: report says Games still without a cover: 99 of 100" "$report" '^Games still without a cover: 99 of 100$'
  if grep -Eq '^Unknown names: .*notes\.png' <<< "$report"; then
    fail "AC-4: notes.png is reported as not an image, not as an unknown name"
  fi
  expect_jpeg "AC-4: cover \$COVERS_OUT/ember-wastes-run.jpg" "$out/ember-wastes-run.jpg" "600x800"
  expect_jpeg "AC-4: wide art \$COVERS_OUT/wide/ember-wastes-run.jpg" "$out/wide/ember-wastes-run.jpg" "1600x900"
  if [ -e "$out/not-a-game.jpg" ] || [ -e "$out/notes.jpg" ]; then
    fail "AC-4: unknown names and non-images are not imported"
  else
    pass "AC-4: unknown names and non-images are not imported"
  fi

  # Second run on the same folder: both outputs are newer than their originals.
  report="$(COVERS_OUT="$out" bash "$IMPORT" "$fixtures" 2>&1)"
  code=$?
  if [ "$code" -eq 0 ]; then
    pass "AC-4: second run exits 0"
  else
    fail "AC-4: second run exits 0 (got $code)"
  fi
  expect_report_line "AC-4: second run says Skipped as unchanged: 2" "$report" '^Skipped as unchanged: 2$'
  expect_report_line "AC-4: second run says Imported: 0" "$report" '^Imported: 0$'

  # A folder that does not exist: one plain line, exit 0.
  local missing="$TMP_DIR/no-such-folder" lines
  report="$(COVERS_OUT="$out" bash "$IMPORT" "$missing" 2>&1)"
  code=$?
  lines="$(grep -c . <<< "$report")"
  if [ "$code" -eq 0 ] && [ "$lines" -eq 1 ] && grep -Fxq -- "No folder $missing; nothing to import." <<< "$report"; then
    pass "AC-4: a missing folder prints one line and exits 0"
  else
    fail "AC-4: a missing folder prints \"No folder $missing; nothing to import.\" and exits 0 (got exit $code, output: $report)"
  fi
}

# --- AC-5: evidence and the committed covers ------------------------------------------------
check_evidence() {
  if [ ! -f "$EVIDENCE" ]; then
    fail "AC-5: $EVIDENCE exists"
  else
    if grep -Eq '^Imported: [0-9]+' "$EVIDENCE" && grep -Eq '^Games still without a cover: [0-9]+ of 100' "$EVIDENCE"; then
      pass "AC-5: $EVIDENCE holds the import report"
    else
      fail "AC-5: $EVIDENCE holds the import report (Imported: and Games still without a cover: lines)"
    fi
    if grep -Eq 'pixelWidth:[[:space:]]*600' "$EVIDENCE" && grep -Eq 'pixelHeight:[[:space:]]*800' "$EVIDENCE"; then
      pass "AC-5: $EVIDENCE shows sips pixelWidth 600 and pixelHeight 800"
    else
      fail "AC-5: $EVIDENCE shows sips pixelWidth 600 and pixelHeight 800"
    fi
  fi

  local count=0 too_big=0 wrong_size=0 cover bytes size
  for cover in "$COVERS"/*.jpg; do
    [ -f "$cover" ] || continue
    count=$((count + 1))
    bytes="$(wc -c < "$cover" | tr -d ' ')"
    if [ "$bytes" -ge "$MAX_COVER_BYTES" ]; then
      echo "      too big: $cover ($bytes bytes)"
      too_big=$((too_big + 1))
    fi
    if command -v sips >/dev/null 2>&1; then
      size="$(image_size "$cover")"
      if [ "$size" != "600x800" ]; then
        echo "      wrong size: $cover (${size:-unreadable})"
        wrong_size=$((wrong_size + 1))
      fi
    fi
  done
  if [ "$count" -eq 0 ]; then
    fail "AC-5: at least one cover in $COVERS"
    return
  fi
  if [ "$too_big" -eq 0 ]; then
    pass "AC-5: all $count covers in $COVERS are under 200 KB"
  else
    fail "AC-5: all $count covers in $COVERS are under 200 KB ($too_big too big)"
  fi
  if ! command -v sips >/dev/null 2>&1; then
    skip "AC-5: sips is not installed, cover sizes not checked"
  elif [ "$wrong_size" -eq 0 ]; then
    pass "AC-5: all $count covers in $COVERS are 600 x 800"
  else
    fail "AC-5: all $count covers in $COVERS are 600 x 800 ($wrong_size wrong)"
  fi

  # Every portrait original on this machine was imported (the run imports all of cover-originals/).
  if [ ! -d "$ORIGINALS" ]; then
    skip "AC-5: $ORIGINALS/ is not on this machine, imports not compared"
    return
  fi
  local original name slug missing=0
  for original in "$ORIGINALS"/*; do
    [ -f "$original" ] || continue
    name="$(basename "$original")"
    slug="${name%.*}"
    # Wide art goes to wide/, so it is not expected among the portrait covers.
    if [[ "$slug" == *-wide ]]; then
      continue
    fi
    if [ ! -f "$COVERS/$slug.jpg" ]; then
      echo "      not imported: $original"
      missing=$((missing + 1))
    fi
  done
  if [ "$missing" -eq 0 ]; then
    pass "AC-5: every original in $ORIGINALS/ has its cover in $COVERS"
  else
    fail "AC-5: every original in $ORIGINALS/ has its cover in $COVERS ($missing missing)"
  fi
}

# --- AC-6: originals stay out of git; the disclosure --------------------------------------
check_originals_and_disclosure() {
  local tracked
  tracked="$(git ls-files -- "$ORIGINALS")"
  if [ -z "$tracked" ]; then
    pass "AC-6: nothing under $ORIGINALS/ is tracked"
  else
    fail "AC-6: nothing under $ORIGINALS/ is tracked (tracked: $tracked)"
  fi
  if grep -Fxq 'cover-originals/' .gitignore; then
    pass "AC-6: .gitignore lists cover-originals/"
  else
    fail "AC-6: .gitignore lists cover-originals/"
  fi

  if [ ! -f "$DISCLOSURE" ]; then
    fail "AC-6: $DISCLOSURE exists"
    return
  fi
  # The section: from a heading containing "Cover art" to the next heading of any level.
  local section
  section="$(awk '/^#+ .*Cover art/ { inside = 1; print; next } /^#+ / { inside = 0 } inside { print }' "$DISCLOSURE")"
  if [ -z "$section" ]; then
    fail "AC-6: $DISCLOSURE has a \"Cover art\" section"
    return
  fi
  pass "AC-6: $DISCLOSURE has a \"Cover art\" section"
  if grep -Fq 'ChatGPT' <<< "$section" && grep -Fq 'gameflix-games.csv' <<< "$section"; then
    pass "AC-6: the Cover art section names ChatGPT and gameflix-games.csv"
  else
    fail "AC-6: the Cover art section names ChatGPT and gameflix-games.csv"
  fi
}

# --- AC-8: the flow check keeps every check it had ----------------------------------------
check_flow_unchanged() {
  if ! git cat-file -e "main:$FLOW_CHECK" 2>/dev/null; then
    fail "AC-8: $FLOW_CHECK exists on main"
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
    # A here-string, not a pipe: with pipefail, grep -q stopping early can make printf fail with
    # SIGPIPE and a present line count as missing (run 30, assumptions.md A-4).
    if ! grep -Fxq -- "$line" <<< "$current"; then
      echo "      missing: $line"
      missing=$((missing + 1))
    fi
  done <<< "$old_lines"
  if [ "$missing" -eq 0 ]; then
    pass "AC-8: all $count expect_* lines of main's $FLOW_CHECK are still in it"
  else
    fail "AC-8: all $count expect_* lines of main's $FLOW_CHECK are still in it ($missing missing)"
  fi
}

# --- AC-8: the flow check has the cover checks -------------------------------------------
check_flow_additions() {
  if grep -Fq '/covers/generated/' "$FLOW_CHECK"; then
    pass "AC-8: $FLOW_CHECK checks /covers/generated/"
  else
    fail "AC-8: $FLOW_CHECK checks /covers/generated/"
  fi
  if grep -Fq '/covers/ember-wastes-run.jpg' "$FLOW_CHECK"; then
    pass "AC-8: $FLOW_CHECK checks /covers/ember-wastes-run.jpg"
  else
    fail "AC-8: $FLOW_CHECK checks /covers/ember-wastes-run.jpg"
  fi
}

# PASS when a HEAD request answers 200 with a Content-Type that starts with the expected type.
expect_head() {
  local path="$1" type="$2" headers code content_type
  headers="$(curl -sI --max-time 10 "$WEB_URL$path" | tr -d '\r')"
  code="$(sed -nE '1s/^HTTP\/[0-9.]+ ([0-9]{3}).*/\1/p' <<< "$headers")"
  content_type="$(grep -i '^content-type:' <<< "$headers" | sed -E 's/^[^:]*:[[:space:]]*//')"
  if [ "$code" = "200" ] && [[ "$content_type" == "$type"* ]]; then
    pass "AC-8 live: $path answers 200 with $type"
  else
    fail "AC-8 live: $path answers 200 with $type (got ${code:-no answer}, ${content_type:-no Content-Type}; needs this run deployed)"
  fi
}

# --- AC-8 live: the running web frontend -------------------------------------------------
check_live() {
  # Connection refused or timeout: the stack is down, so the live part cannot be judged.
  if ! curl -s -o /dev/null --max-time 10 "$WEB_URL/"; then
    skip "AC-8 live: the web frontend does not answer at $WEB_URL (stack down)"
    return
  fi
  expect_head "/covers/generated/ember-wastes-run.svg" "image/svg+xml"
  expect_head "/covers/ember-wastes-run.jpg" "image/jpeg"

  local html
  html="$(curl -s --max-time 20 -H 'Accept: text/html' "$WEB_URL/")"
  if grep -Fq '/covers/' <<< "$html"; then
    pass "AC-8 live: the catalog page contains /covers/"
  else
    fail "AC-8 live: the catalog page contains /covers/ (needs this run deployed)"
  fi

  # No broken images: every src under /covers/ is a generated SVG or a file that is in this
  # folder's static/covers/ (the seed's coverImage paths point at files that may not exist).
  local sources src broken=0 total=0
  sources="$(grep -oE 'src="/covers/[^"]*"' <<< "$html" | sed -E 's/^src="//; s/"$//')"
  while IFS= read -r src; do
    [ -z "$src" ] && continue
    total=$((total + 1))
    if [[ "$src" =~ ^/covers/generated/[a-z0-9-]+\.svg$ ]]; then
      continue
    fi
    if [ ! -f "web-frontend/src/main/resources/static$src" ]; then
      echo "      no such file: $src"
      broken=$((broken + 1))
    fi
  done <<< "$sources"
  if [ "$total" -gt 0 ] && [ "$broken" -eq 0 ]; then
    pass "AC-8 live: all $total cover images on the catalog page are generated or exist in $COVERS"
  else
    fail "AC-8 live: all $total cover images on the catalog page are generated or exist in $COVERS ($broken missing; needs this run deployed)"
  fi
}

# AC-4 (added after the review, D-118 "crop from the top"): a 300 x 600 picture whose top 100
# rows are red and the rest blue is imported; the top row of the cover must be red. With a crop
# from the centre (the bug the review found) it is blue.
check_top_crop() {
  if ! command -v sips >/dev/null 2>&1 || ! command -v python3 >/dev/null 2>&1; then
    skip "AC-4: top crop (needs sips and python3)"
    return
  fi
  local dir="$TMP_DIR/top" out="$TMP_DIR/top-out"
  mkdir -p "$dir" "$out"
  # Python's standard library writes the test PNG (zlib and struct only).
  python3 -I - "$dir/ember-wastes-run.png" <<'PY'
import struct, sys, zlib
width, height = 300, 600
rows = b""
for y in range(height):
    pixel = b"\xff\x00\x00" if y < 100 else b"\x00\x00\xff"
    rows += b"\x00" + pixel * width
def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
png += chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
open(sys.argv[1], "wb").write(png)
PY
  COVERS_OUT="$out" bash "$IMPORT" "$dir" >/dev/null 2>&1
  # The cover's top-left pixel, read from a BMP copy (bottom-up rows, blue-green-red order).
  sips -s format bmp "$out/ember-wastes-run.jpg" --out "$TMP_DIR/top.bmp" >/dev/null 2>&1
  local colour
  colour="$(python3 -I - "$TMP_DIR/top.bmp" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
offset = struct.unpack("<I", data[10:14])[0]
width, height = struct.unpack("<ii", data[18:26])
bits = struct.unpack("<H", data[28:30])[0]
row_size = ((bits * width + 31) // 32) * 4
top = offset + (height - 1) * row_size if height > 0 else offset
b, g, r = data[top], data[top + 1], data[top + 2]
print("red" if r > 200 and b < 60 else "blue" if b > 200 and r < 60 else "other")
PY
)"
  if [ "$colour" = "red" ]; then
    pass "AC-4: the cover keeps the top of the original (top row red)"
  else
    fail "AC-4: the cover keeps the top of the original (top row is $colour)"
  fi
}

check_import
check_top_crop
check_evidence
check_originals_and_disclosure
check_flow_unchanged
check_flow_additions
check_live

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
