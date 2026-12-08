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

# The slug becomes a folder name, so allow only lower-case letters, digits and dashes.
case "$SLUG" in
  ""|*[!a-z0-9-]*) echo "The run slug may contain only a-z, 0-9 and -: $SLUG"; exit 2 ;;
esac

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

# Chrome photographs its own error page when the site is down, so check the site first.
if ! curl -fsS -o /dev/null --max-time 10 "$BASE/"; then
  echo "The web frontend does not answer at $BASE; start the stack first (docker compose up -d)."
  exit 1
fi

OUT="$ROOT/docs/evidence/screens/$SLUG"
mkdir -p "$OUT"

# Each line: the file name, then the page path.
PAGES="home.png /
game-1.png /games/1
plans.png /plans
login.png /login
register.png /register"

# A throw-away Chrome profile in the system's temporary folder (mktemp -d makes a new, empty
# one), so the screenshots never use the person's own cookies; it is removed at the end.
profile="$(mktemp -d)"
trap 'rm -rf "${profile:?}"' EXIT
# Chrome's own messages go to this file, shown only if a screenshot fails.
chrome_log="$profile/chrome.log"

failed=0
while read -r file path; do
  rm -f "$OUT/$file"
  "$chrome" --headless=new --disable-gpu --hide-scrollbars --no-first-run \
    --user-data-dir="$profile" --window-size=1440,1000 \
    --screenshot="$OUT/$file" "$BASE$path" >"$chrome_log" 2>&1 || true
  # -s: the file exists and is not empty.
  if [ -s "$OUT/$file" ]; then
    echo "saved docs/evidence/screens/$SLUG/$file ($BASE$path)"
  else
    echo "FAILED $file ($BASE$path); Chrome said:"
    cat "$chrome_log"
    failed=1
  fi
done <<< "$PAGES"
exit "$failed"
