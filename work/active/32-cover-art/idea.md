# Cover art

## Goal
Serve real cover images from the app, import them from Debra's originals with one script, and
show a generated cover for any game that has none yet.

## Who it is for
Anyone browsing; Debra, who drops new images in a folder and runs one command.

## Behavior
- `scripts/import-covers.sh [folder]` (default `cover-originals/`, which is git-ignored):
  for each image named `<slug>.png|jpg|jpeg|webp`, crop to 3:4 **keeping the top edge** (the
  bottom of each original is empty by design), resize to 600 by 800 and write
  `web-frontend/src/main/resources/static/covers/<slug>.jpg` at JPEG quality 80. A file named
  `<slug>-wide.*` becomes 1600 by 900 at `static/covers/wide/<slug>.jpg`. Uses macOS `sips`.
- Example: `cover-originals/ember-wastes-run.png` (1024 by 1536) → `static/covers/ember-wastes-run.jpg`,
  600 by 800, under 200 KB.
- The script ends with a report: imported, skipped as unchanged, **file names that match no
  slug in `games.json`**, and how many of the 100 games still have no cover.
- Failure cases: an unknown file name is reported and not imported; a file that is not an
  image is reported; a missing folder prints one plain line and exits 0.
- The frontend resolves a game's cover in one class, `CoverResolver`: if
  `static/covers/<slug>.jpg` exists, use `/covers/<slug>.jpg`; otherwise
  `/covers/generated/<slug>.svg`. Same for wide art, which may be absent (null).
- `GET /covers/generated/{slug}.svg` returns a 600 by 800 SVG built from the slug: one of eight
  dark palettes and one of four shape layouts (see the cover cards in
  `docs/design/reference/catalog.dc.html`), chosen by a hash of the slug, so a game always gets
  the same picture. No text in the image. `Cache-Control: public, max-age=86400`.
- An administrator-entered `coverImage` that is a full `https://` URL is still used as given.
- Run the import once in this run against whatever is in `cover-originals/` now.

## Out of scope
Generating or editing artwork. Laying out pages (run 33). Uploading images through the
administrator form.

## Constraints
Originals are never committed (`cover-originals/` in `.gitignore`). `docs/AI_DISCLOSURE.md`
gains a section: cover art generated with ChatGPT from the prompts in
`docs/design/gameflix-games.csv`, selected by Debra. Images need `alt` text: the game title
plus "cover".

## Depends on
31-catalog-data.

## Done when
1. `scripts/verify.sh` passes.
2. `CoverResolver` tests: file present → the file path; absent → the generated path; wide
   absent → null; an `https://` cover is passed through.
3. A controller test: the generated SVG for one slug is identical on two calls, differs for a
   second slug, contains no `<text>` element and has the cache header.
4. A test of the import report logic with fixture file names: one matching slug, one unknown
   name, one wide file.
5. Evidence: the script's report from this run, and `sips -g pixelWidth -g pixelHeight` for one
   imported cover showing 600 by 800 (or a line that `cover-originals/` was empty).
6. `git status` shows nothing from `cover-originals/` staged or tracked.
