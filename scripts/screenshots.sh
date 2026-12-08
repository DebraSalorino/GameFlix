#!/usr/bin/env bash
# screenshots.sh: saves screenshots of five public pages with headless Google Chrome, as evidence
# of how a UX run looks (run 30; docs/design/DESIGN.md).
#
# Usage: scripts/screenshots.sh [run-slug]
#   run-slug   folder name under docs/evidence/screens/ (default 30-design-foundation)
#   BASE_URL   the web frontend (default http://localhost:8081); the stack must be running
#   CHROME_APP the Chrome program to use (default: the macOS app, then google-chrome or chromium)
#
# Pages are taken signed out, 1440 by 1000 pixels. Without Chrome it says so and exits 0, so a
# machine without Chrome is not a failure.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SLUG="${1:-30-design-foundation}"
BASE="${BASE_URL:-http://localhost:8081}"

# Find Chrome: an explicit CHROME_APP wins; otherwise the macOS app, then the Linux names.
chrome=""
if [ -n "${CHROME_APP:-}" ]; then
  if [ -x "$CHROME_APP" ]; then
    chrome="$CHROME_APP"
  fi
elif [ -x "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" ]; then
  chrome="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
else
  for name in google-chrome chromium chromium-browser; do
    if command -v "$name" >/dev/null 2>&1; then
      chrome="$(command -v "$name")"
      break
    fi
  done
fi
if [ -z "$chrome" ]; then
  echo "Chrome not found; no screenshots taken."
  exit 0
fi

OUT="$ROOT/docs/evidence/screens/$SLUG"
mkdir -p "$OUT"

# Each line: the file name, then the page path.
PAGES="home.png /
game-1.png /games/1
plans.png /plans
login.png /login
register.png /register"

# A throw-away Chrome profile, so the screenshots never use the person's own cookies.
profile="$(mktemp -d)"
trap 'rm -rf "$profile"' EXIT

while read -r file path; do
  "$chrome" --headless=new --disable-gpu --hide-scrollbars --no-first-run \
    --user-data-dir="$profile" --window-size=1440,1000 \
    --screenshot="$OUT/$file" "$BASE$path" >/dev/null 2>&1
  echo "saved docs/evidence/screens/$SLUG/$file ($BASE$path)"
done <<< "$PAGES"
