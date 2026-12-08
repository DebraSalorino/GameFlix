# Walkthrough: cover art (run 32; D-116, D-118)

Each game shows a cover picture. There are two kinds: a file made from Debra's ChatGPT art, and a
cover drawn by the app for games that have no file yet. A page never shows a broken image.

## 1. Importing the art (`scripts/import-covers.sh`)
Debra saves the originals in `cover-originals/` (git ignores it), named after the game's slug
(`ember-wastes-run.png`). The script:
1. Reads every slug from `catalog-service/src/main/resources/seed/games.json` with `jq`.
2. For each file: `dimensions` asks `sips` for its width and height (a file that is not a
   picture gets `<nil>` and goes under "Not images"); a name that matches no slug goes under
   "Unknown names".
3. Skips the file when its cover exists and the original is not newer.
4. `crop_and_resize`: crops to 3:4 from the top-left corner (the bottom of each original is empty
   by design), resizes to 600 × 800 and saves a JPEG at quality 80, or 70 or 60 if needed to stay
   under 200 KB. `<slug>-wide.png` becomes a 1600 × 900 picture in `covers/wide/`.
5. Prints the report (Imported, Skipped as unchanged, Unknown names, Not images, Games still
   without a cover).

`COVERS_OUT` sends the output elsewhere (the acceptance test uses a temporary folder).

## 2. Choosing the picture (`CoverResolver`)
`CoverResolver.cover(slug, coverImage)`:
- `coverImage` starting with `https://` (an administrator's address) → used as given.
- otherwise a key: the slug if it is only `a-z`, `0-9` and `-`; else the name inside
  `/covers/<name>.jpg`; else `game`. (SECURITY: only such a name is ever looked up, so `../`
  cannot leave the covers folder.)
- `static/covers/<key>.jpg` on the classpath → `/covers/<key>.jpg`; else
  `/covers/generated/<key>.svg`.

Templates call it through each record's `coverUrl()` (`GameSummary`, `GameDetail`,
`FavoriteGame`, `PlayedGame`), because Thymeleaf 3.1 will not call a static class from `th:src`
(A-1). The `alt` text is the title plus " cover".

## 3. Drawing a cover (`CoverController`)
`GET /covers/generated/{slug}.svg`: a slug that is not `[a-z0-9-]{1,80}` → 404. Otherwise
`svg(slug)` takes `slug.hashCode()`: `floorMod(hash, 8)` picks one of eight dark palettes and
`floorMod(hash / 8, 4)` one of four layouts of flat shapes (sun and hills, planet and ring, shards,
rings). The slug is never written into the SVG, and there is no text. The response is
`image/svg+xml` with `Cache-Control: public, max-age=86400`.

## Tests
`CoverResolverTest`, `CoverControllerTest`, `CoverImagesWebTest` (catalog page src and alt; no
template uses `coverImage` directly); flow checks "imported cover served as JPEG", "generated
cover served as SVG", "catalog images come from /covers/";
`work/done/32-cover-art/acceptance.sh` (runs the import on a fixture folder).

## Try it
`scripts/import-covers.sh` (report only, when nothing changed); open
http://localhost:8081/covers/generated/nebula-courier.svg and http://localhost:8081/?q=ember.
