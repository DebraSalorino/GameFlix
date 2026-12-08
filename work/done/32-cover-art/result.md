# Result: 32-cover-art

**Status:** done, 2026-12-08. D-116, D-118.

**Built:** `scripts/import-covers.sh` (sips + jq: top crop to 3:4, 600 × 800 JPEG under 200 KB,
`-wide` art to 1600 × 900, report with skipped, unknown, not-image and failed files); ten covers
imported from `cover-originals/` (git-ignored); `CoverResolver` (file, else drawn cover; https
passed through; only `[a-z0-9-]` names looked up); `CoverController`
(`/covers/generated/{slug}.svg`, 8 palettes × 4 layouts, no text, cached a day); every game image
uses `coverUrl()` and alt "<title> cover"; web `GameSummary.slug`; AI_DISCLOSURE "Cover art".

**Verify:** full `scripts/verify.sh` PASS (153 flow checks, five new); `acceptance.sh` 30 of 30;
earlier runs' acceptance scripts pass; axe gate PASS on `/`, `/?q=ember`, `/games/1`
(`docs/evidence/a11y/32-cover-art/`); screenshots in `docs/evidence/screens/32-cover-art/`.

**Review:** 1 blocker (centre crop: sips ignores offset `0 0`), 3 should-fix, 7 nits; blocker and
should-fix 2 and 3 fixed, 4 recorded as a known limitation (`review.md`, A-8, A-9).

**Known gaps:** 90 games show drawn covers until Debra adds art; portrait covers in 16:9 cards
until run 33; the import needs macOS.

**Other ideas (not built):** slug in Catalog's detail, favorites and history responses;
a `Failed:` test with a corrupt image.
