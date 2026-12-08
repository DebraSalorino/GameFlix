# Result: 33-catalog-page

**Status:** done, 2026-12-08. D-114, D-120 (D-122 pending: the hero is Saltglass on a reset).

**Built:** the catalog page after the mockup: hero (featured game, plan and Leaving badges, meta
line, one "Play now" or "Details" link), genre chips with `aria-current="true"` and an
availability and region form, rows "Jump back in", "New on GameFlix", "Last chance to play",
"Popular on GameFlix", then "All games" (24 a page). One `cover-card` fragment; web
`GameSummary.leavingOn`, `GameRows`, `GenreChip`; `CatalogClient.homeRows()`.

**Verify:** full `scripts/verify.sh` PASS (160 flow checks, six new); web tests 333;
`acceptance.sh` 19 of 19; axe gate PASS on `/`, `/?q=ember`, `/?genre=Puzzle`; screenshots
including 375px.

**Review:** no blocker, 4 should-fix (all fixed), 9 nits (`review.md`).

**Known gaps:** the game, favorites and history pages still use the release 2 layout (runs 35,
36); one column of cards on a phone.

**Other ideas (not built):** a "see all" link on each row; a phone layout with two narrower columns.
