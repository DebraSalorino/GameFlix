# Assumptions: 31-catalog-data

- **A-1 (featured game):** the rule in idea.md ("the visible leaving-soon game with the nearest
  end date") picks **Saltglass** (licence ends 4 days after the first start), not Ember Wastes
  Run (7 days), which run 33's idea gives as the example hero. The rule is followed; the example
  disagrees with the data. D-122 (Debra may prefer Ember Wastes Run as the hero: then Saltglass's
  `licenseEndOffsetDays` in `seed/games.json` could become 8 or more).
- **A-2 (cover paths):** the data file's `coverImage` values are `/covers/<slug>.jpg`, which the
  web frontend does not serve until run 32. Between this run and run 32 the catalog shows empty
  image boxes (alt text only), instead of placehold.co images. Run 32 is the next run.
- **A-3:** no expected value in `scripts/flow-check.sh` had to change: "Lantern Moth Puzzleworks"
  is still on the first page (7th newest of 94) and "Quiet Harbor Lights" is 5th of 18 for
  Puzzle and EU. Two checks were added.
- **A-4:** the security test asserts 200 for `/api/v1/games/rows` (not just "not 401"):
  `/rows` also matched the public `/api/v1/games/{gameId}` pattern before, and answered 400.
- **A-5 (one flow check's page changed):** "leaving soon badge" looked for "Leaving soon" on the
  first page of `/`. With 94 games the first page is the 12 newest and none is leaving soon, so
  the check now reads `/?q=ember+wastes` (Ember Wastes Run leaves 7 days after a reset). The
  `expect_text` line and its expected text are unchanged; it proves the same rule (idea.md
  Constraints).
