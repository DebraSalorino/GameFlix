# Result: 12-search

**Status:** done · SPEC-R2 6.4; REQ-CAT-015 to 017; D-36, D-70

## What was built
- `GameService.searchScore` (4 start, 3 contains, 2 word starts, 1 typos by word length, 0 none),
  `editDistance` (Levenshtein), relevance order after the filters, paging after ordering. No library.
- Flow check: "embr" finds Ember Wastes Run (81 checks). Tests: 312 → 332.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 81 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 7 passed, 0 failed, 0 skipped`.

## Known gaps
- Mixed typo + word-start queries find nothing (spec as written; question in STATUS).
