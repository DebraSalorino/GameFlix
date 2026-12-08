#!/usr/bin/env bash
# import-covers.sh: turns Debra's cover art originals into the covers the web frontend serves
# (run 32; docs/design/DESIGN.md "Covers"; D-116, D-118).
#
# Usage: scripts/import-covers.sh [folder]
#   folder      the originals (default cover-originals/, which git ignores)
#   COVERS_OUT  where the covers go (default web-frontend/src/main/resources/static/covers)
#
# For each image named after a game's slug in seed/games.json:
#   <slug>.png|jpg|jpeg|webp       → crop to 3:4 keeping the top edge (the bottom of each
#                                    original is empty by design), 600 x 800, JPEG quality 80
#                                    (70 or 60 if needed to stay under 200 KB)
#                                    → $COVERS_OUT/<slug>.jpg
#   <slug>-wide.png|jpg|jpeg|webp  → crop to 16:9 keeping the top edge, 1600 x 900
#                                    → $COVERS_OUT/wide/<slug>.jpg
# A cover whose original is not newer than it is skipped. Names that match no game, and files that
# are not images, are reported and left alone. Ends with a report. Needs macOS sips and jq.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
IN="${1:-$ROOT/cover-originals}"
OUT="${COVERS_OUT:-$ROOT/web-frontend/src/main/resources/static/covers}"
GAMES_JSON="$ROOT/catalog-service/src/main/resources/seed/games.json"

for tool in sips jq; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "$tool is not installed; this script needs macOS sips and jq."
    exit 1
  fi
done

if [ ! -d "$IN" ]; then
  echo "No folder $IN; nothing to import."
  exit 0
fi

# Every slug in the catalog's data file, one per line, to check names against.
slugs="$(jq -r '.[].slug' "$GAMES_JSON")"
total_games="$(grep -c . <<< "$slugs")"

mkdir -p "$OUT/wide"
# (Names are listed with spaces between them, so a file name with a space reads as two.)
# A temporary folder for the in-between images (mktemp -d makes a new, empty one), removed at the end.
work="$(mktemp -d)"
trap 'rm -rf "${work:?}"' EXIT

imported=0
skipped=0
unknown=""
not_images=""
failed=""

# Prints "<width> <height>" of an image, or nothing when sips cannot read it as one.
dimensions() {
  local info width height
  info="$(sips -g pixelWidth -g pixelHeight "$1" 2>/dev/null || true)"
  width="$(awk '/pixelWidth/ {print $2}' <<< "$info")"
  height="$(awk '/pixelHeight/ {print $2}' <<< "$info")"
  # sips prints "<nil>" for a file that is not an image: accept only whole numbers.
  case "$width$height" in
    ''|*[!0-9]*) return 0 ;;
  esac
  echo "$width $height"
}

# Crops an image to the shape target_w:target_h, keeping the top-left corner, resizes it to
# target_w x target_h and writes a JPEG. Arguments: source, destination, target_w, target_h.
crop_and_resize() {
  local source="$1" dest="$2" target_w="$3" target_h="$4"
  local size width height crop_w crop_h
  size="$(dimensions "$source")"
  width="${size% *}"
  height="${size#* }"
  # The tallest crop of the full width that has the target shape...
  crop_w="$width"
  crop_h=$(( width * target_h / target_w ))
  # ...unless the image is not that tall: then the widest crop of the full height.
  if [ "$crop_h" -gt "$height" ]; then
    crop_h="$height"
    crop_w=$(( height * target_w / target_h ))
  fi
  # --cropOffset takes the row, then the column, of the crop's top-left corner; -c takes height,
  # then width. sips treats the offset "0 0" as "no offset" and crops from the centre (run 32
  # review), so the offset is 0 1 (start at the top) or 1 0 (start at the left edge): one
  # line of pixels is lost, which the resize hides.
  local offset_row=0 offset_col=1
  if [ "$crop_w" -lt "$width" ]; then
    offset_row=1
    offset_col=0
  fi
  sips --cropOffset "$offset_row" "$offset_col" -c "$crop_h" "$crop_w" "$source" --out "$work/crop.png" >/dev/null || return 1
  # -z resizes to height, then width.
  sips -z "$target_h" "$target_w" "$work/crop.png" --out "$work/sized.png" >/dev/null || return 1
  # JPEG quality 80; a busy picture that is still over 200 KB is saved again at 70, then 60
  # (DESIGN.md keeps each cover under 200 KB so the catalog page loads quickly).
  local quality
  for quality in 80 70 60; do
    sips -s format jpeg -s formatOptions "$quality" "$work/sized.png" --out "$dest" >/dev/null || return 1
    if [ "$(stat -f %z "$dest")" -lt 204800 ]; then
      return 0
    fi
  done
  echo "warning: $(basename "$dest") is still over 200 KB at quality 60"
}

for file in "$IN"/*; do
  [ -f "$file" ] || continue
  name="$(basename "$file")"
  base="${name%.*}"
  ext="$(tr '[:upper:]' '[:lower:]' <<< "${name##*.}")"
  case "$ext" in
    png|jpg|jpeg|webp) ;;
    *) continue ;;
  esac

  # "<slug>-wide" is wide art; anything else names a portrait cover.
  if [ "${base%-wide}" != "$base" ]; then
    slug="${base%-wide}"
    dest="$OUT/wide/$slug.jpg"
    target_w=1600
    target_h=900
  else
    slug="$base"
    dest="$OUT/$slug.jpg"
    target_w=600
    target_h=800
  fi

  # First "is it a picture at all", then "is it named after a game".
  if [ -z "$(dimensions "$file")" ]; then
    not_images="$not_images $name"
    continue
  fi
  if ! grep -Fxq -- "$slug" <<< "$slugs"; then
    unknown="$unknown $name"
    continue
  fi
  # Skip when the original is not newer than the cover (-nt: "newer than"), so the cover was
  # made from this very file. (File times are compared to the second.)
  if [ -f "$dest" ] && ! [ "$file" -nt "$dest" ]; then
    skipped=$((skipped + 1))
    continue
  fi
  # "if !": a sips failure is reported and the half-written cover removed, instead of set -e
  # stopping the whole import without a report.
  if ! crop_and_resize "$file" "$dest" "$target_w" "$target_h"; then
    rm -f "$dest"
    failed="$failed $name"
    continue
  fi
  echo "imported $name -> ${dest#"$ROOT"/}"
  imported=$((imported + 1))
done

# How many games still have no portrait cover file.
missing=0
while read -r slug; do
  [ -f "$OUT/$slug.jpg" ] || missing=$((missing + 1))
done <<< "$slugs"

echo "Imported: $imported"
echo "Skipped as unchanged: $skipped"
echo "Unknown names:${unknown:- none}"
echo "Not images:${not_images:- none}"
echo "Failed:${failed:- none}"
echo "Games still without a cover: $missing of $total_games"
