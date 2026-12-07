# Review: 12-search

Independent review of `git diff main...HEAD` (branch `run/12-search`, head d85b93c) against
`spec.md` (contract, AC-1 to AC-6), `idea.md`, `assumptions.md`, SPEC-R2 6.4, D-36, D-70,
`docs/architecture.md` and `docs/conventions.md`.

What I ran: `work/active/12-search/acceptance.sh` (7 passed, 0 failed, 0 skipped). Catalog unit
tests through `scripts/with-env.sh catalog ./mvnw -q -B test`: 11 suites, no failures,
`GameServiceTest` 40 tests. I also sent 11 read-only GETs to 8082 and 8081.

**Blockers: none.** The scoring matches the spec table. I checked `ember` 4, `wastes` 3,
`was ru` 2, `embr` 1, `wastelnd` 0 and `xyz` 0, plus the tests and the live stack.
- **Edit distance:** standard two-row Levenshtein, correct for empty strings.
- **Word splitting:** the regex `"[^\\p{L}\\p{N}]+"` is escaped correctly for Java, and empty
  pieces are dropped.
- **Order and paging:** filters run before scoring, score 0 is dropped, and the page is cut
  after sorting. `totalElements` counts only the matches. The sort is stable, so equal scores
  keep newest release first, then id.
- **HashMap of `Game`:** `Game` has no `equals` or `hashCode`, so the map uses object
  identity. That is safe because the same objects are put in and read back.
- **Long queries:** `GameSearchParams.q` has `@Size(max = 100)`. A live 101-character query
  returned 400. Edit distance on at most 100 characters across 12 games costs very little, so
  long queries cannot overload the service.
- **No-results state:** the frontend still shows it: `/?q=xyz` and `/?q=!!!` both show
  "No games matched".

## Findings

1. **should-fix: a typo in one word and a word prefix in another scores 0.**
   `GameService.java:364` (`searchScore`, score-1 loop).
   - **What happens:** score 2 requires every query word to be a prefix. Score 1 requires every
     query word to be within its typo distance of a whole title word. A query that mixes the
     two passes neither. Live: `GET /api/v1/games?q=embr%20was` returns totalElements 0.
     "embr" is a typo of "ember", and "was" is a prefix of "wastes" that is 3 edits from the
     whole word.
   - **Is it wrong?** No. This follows the SPEC-R2 6.4 rule word for word, so the code needs no
     change.
   - **Why it matters:** it is the most likely way a user meets this search, because people
     make a typo in the first word while still typing the second. On camera it looks like a
     bug.
   - **Fix:** record it as an assumption or a `KNOWN_LIMITATIONS.md` line, so it is a known
     choice and not a surprise. Changing the behavior needs a spec change from Debra.

2. **should-fix: two Javadocs now describe the old search.**
   - `GameService.java:61`: `searchGames` says "Searches the visible games, newest release
     first". With a `q`, the results are now ordered by score first.
   - `dto/GameSearchParams.java:19`: `@param q` says "part of a title, matched ignoring letter
     case; blank means no title filter". That is the old substring rule from D-07, now
     reversed by D-65.
   - **Why it matters:** `conventions.md` requires every method's Javadoc to say what it does,
     and Debra has to explain these lines. A Javadoc that contradicts the code is a trap during
     the video.

3. **should-fix: the typo limits by word length have no tests.**
   `GameService.java:440-446` (`allowedTypos`) against `GameServiceTest` (search section).
   - **What is untested:** the 3/4 and 7/8 letter boundaries. Only "embr" (4 letters, allowed
     1) and "wastelnd" (8 letters, distance 3, so 0 whatever the limit) touch the rule.
   - **Edits that would still pass:** changing `<= 3` to `<= 2` (3-letter words get one typo,
     so "sun" matches "run", the exact case the Javadoc promises to prevent). Changing `<= 7`
     to `<= 6`. Allowing more typos for 8+ letters. All tests stay green after each of these.
   - **Also untested:** assumption 2 (equal scores keep newest release first) and assumption 3
     (a punctuation-only query scores 0).
   - **Suggested tests:** `searchScore(EMBER, "sun")` is 0. `searchScore("Starfall Drift",
     "drifd")` is 1 (5 letters, 1 edit). An 8-letter word 2 edits away scores 1. Two games
     with the same score come back in release order. `searchScore(EMBER, "!!!")` is 0.
   - **Why it matters:** these are the rules REQ-CAT-016 names, and nothing guards them.

4. **nit: a whole-word match can rank below a match at the start of a longer word.**
   `GameService.java:375-380`.
   - **What happens:** live, `q=run` returns "Rune Ledger Tactics" (score 4, the title starts
     with "run") before "Ember Wastes Run" (score 3, contains it). Similarly, `ember  wastes`
     with two spaces, or `ember-wastes`, drops to score 2 because rules 4 and 3 compare the raw
     query.
   - **Is it wrong?** No. Both follow the spec and assumption 1.
   - **Why it matters:** worth one sentence in `docs/walkthroughs/search.md`, so the demo
     ordering is not a surprise.

5. **nit: one reflowed comment is now longer than its neighbours.**
   `GameService.java:81` is 105 characters. The comment was rewrapped in this run; its
   neighbours are at most 100.

## Not a defect, checked
- **Unicode:** `editDistance` compares Java `char`s, as assumption 4 records. A lowercase
  letter with a combining mark, such as "İ" becoming "i" plus a dot, would split a word,
  because combining marks are not `\p{L}`. No seeded title is affected.
- **Tests:** none were weakened. The diff only adds the search section and the
  `gameReleased` helper. No existing test used `q`.
- **Flow check:** the new `embr` check sits after the existing `zzzz` empty-state check, and
  that check still passes, because `zzzz` matches nothing live.
- **Records:** CHANGELOG, VERIFICATION ("15 search tests", which matches the count) and the
  walkthrough are consistent with the code. Removing the "Typo-tolerant search" row from
  KNOWN_LIMITATIONS is correct, because D-65 reverses D-07. D-70 is still "Pending review",
  which is Debra's to settle and outside this run.

## Resolution (by the builder, after the review)
1. Recorded (KNOWN_LIMITATIONS, walkthrough) and asked in STATUS "Questions for Debra": the code
   follows SPEC-R2 6.4 word for word; letting each word pass on prefix OR typo would be a spec change.
2. Fixed: `searchGames` and `GameSearchParams.q` Javadocs.
3. Fixed: tests for 3-letter (no typo), 4–7 (one), 8+ (two) boundaries, punctuation-only, and
   same-score release order.
4. Recorded in the walkthrough.
5. Fixed: the comment is rewrapped.
