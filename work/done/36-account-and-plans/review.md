# Review: 36-account-and-plans

Independent review of `git diff main..HEAD` on `run/36-account-and-plans`.

## Verdict
**Approve with should-fixes.** No blockers. I compared every form field name, action URL,
parameter and message text with `main`, `scripts/flow-check.sh` and the existing tests, and all
of them are kept. `web-frontend` tests pass (`./mvnw -B -q test`, exit 0). Things I checked and
found correct:
- **heartbeat.js still works.** It reads `#heartbeat-status`, `document.currentScript`'s
  `data-session-id` and its `data-interval-seconds`. The template keeps all three.
- **`playCover` catches the right exceptions.** For a hidden or missing game, `getGame` throws
  `HttpClientErrorException.NotFound`. That class extends `HttpStatusCodeException`, then
  `RestClientResponseException`, then `RestClientException`, so it is caught. So are timeouts
  and connection errors (`ResourceAccessException`, also a `RestClientException`) and a null
  body.
- **The account page lost nothing.** Every notice, conditional and section is still there.
  The `div.gf-account` and `section` tags open and close in balance.
- **The plan ordering assumption holds.** `includesLines` assumes the plans arrive lowest tier
  first, and Subscription does list them that way (`findAllByOrderByTierRankAsc`).
- **The `th:block` wrapping on favorites and history is correct.** Thymeleaf runs fragment
  inclusion before `th:if`, so the condition has to sit on a wrapping `th:block`.

## Findings

1. **should-fix — `gameflix.css:982-997` redefines `.gf-details` and silently changes the game
   page.** Run 35 already defines `.gf-details` at `gameflix.css:903-915`, for the game page's
   "About this game" list (`game.html:87`). The new rule is grouped with `.gf-summary` and
   overrides it later in the file:
   - margin `0` becomes `0 0 24px`;
   - `dt` font-weight 500 becomes 400;
   - columns `1fr` become `minmax(0, 1fr)`.

   So the game page changes even though this run did not mean to touch it. Two rules with one
   name are also hard to explain on camera.
   *Fix:* take `.gf-details` out of the new selectors and keep only `.gf-summary`. Either let the
   account list use the existing run-35 rule, or give it `gf-summary` as well (and add any
   account-only margin as its own rule).

2. **should-fix — `account.html:73` and `account.html:94`: wide tables scroll the whole panel,
   not inside their own box.** `.gf-account .gf-panel { overflow-x: auto }`
   (`gameflix.css:1047`) makes the whole section scroll sideways, heading and caption included.
   The Sessions table has 6 columns, two of them `yyyy-MM-dd HH:mm:ss` timestamps, so it is
   wider than about 770px. That is wider than half of the 1360px container (about 600px of
   content), so the panel scrolls sideways even on a desktop. This goes against DESIGN.md rule 5
   ("tables scroll inside their own box"), and the CSS's own table comment (`gameflix.css:452`)
   says to use `.table-responsive`.
   *Fix:* wrap both tables in `<div class="table-responsive">` and remove the
   `.gf-account .gf-panel` overflow rule. Optionally, give the Sessions panel
   `grid-column: 1 / -1` so it spans both columns.

3. **should-fix — `favorites.html:19`, `history.html:21`: the heading level skips from h1 to
   h3.** The shared card's title is an `h3` (`fragments.html:105`, and `:614` in the new
   `cover-card-gone`). These pages have no `h2`, but before this run the titles were `h2`. axe's
   `heading-order` check (moderate, so the critical/serious gate does not catch it) flags this,
   and screen-reader heading navigation suffers.
   *Fix (simplest):* add `<h2 class="visually-hidden">Your favorites</h2>` and
   `<h2 class="visually-hidden">Played games</h2>` before each `div.gf-grid`.

4. **should-fix — `gameflix.css:120-127` (no new rule): panel headings are too large.** The run
   removed the `h4`/`h5` classes from the `h2`s in the plan and account panels, and from the
   `h3`s "Your data" and "Delete your account". Nothing sizes them now, so Bootstrap's defaults
   apply: h2 is about 32px and h3 about 28px. DESIGN.md says a section heading is 26px.
   *Fix:* add `.gf-panel h2 { font-size: 26px; }` and `.gf-panel h3 { font-size: 20px; }` to
   the Panels section of the CSS.

5. **should-fix (or record) — `PlayedGame.java:51-58`: `tierRequired()` is never used.** The
   history page passes `null` as the plan name, so nothing reads `tierRequired`. Its Javadoc
   ("Read by the shared cover card's callers for the plan badge") is untrue for history. This is
   code Debra would have to explain without a reason. `genres()` and `leavingSoon()` are needed,
   because the fragment reads `game.genres` and `game.leavingSoon`.
   *Fix:* remove `tierRequired()` and update spec.md's contract line for History and A-4, or
   correct the Javadoc to say why it exists.

6. **nit — `gameflix.css:1098`: a gone card still looks clickable.** `.gf-card:hover
   .gf-card-art` lifts the art and draws the 2px focus-colour ring, and this applies to
   `gf-card-gone` too, which has no link.
   *Fix:* add `.gf-card-gone:hover .gf-card-art { margin: 0 0 4px; box-shadow: none; }`.

7. **nit — `history.html:21-22`: "Last played" looks different on available and gone cards.**
   On an available card it is the card's note (`gf-note`, muted, 14px). On a gone card it is a
   `gf-grid-item-line` paragraph (`--gf-text-2`, 16px).
   *Fix:* use the same style for both, for example the class `gf-note` on the gone card's line.

8. **nit — `SubscriptionPageController.java:217-227`: the Javadoc and the catch name describe
   only an outage.** The Javadoc says "if Catalog does not answer" and the catch variable is
   `catalogDown`, but the same catch also covers a 404 for a hidden or removed game.
   *Fix:* "if Catalog does not answer or no longer shows the game (404)", and rename the
   variable to `noCover`. Also add a test where `getGame` throws
   `HttpClientErrorException.NotFound`. `PlayPageDesignTest` only covers
   `ResourceAccessException`, plus null through `PlayHeartbeatTest`'s unstubbed mock.

9. **nit — `plans.html:788,790`: "Current plan" compares plan names, while the actions compare
   tier ranks.** This is what `main` did, and it works: the names come from the same Subscription
   table. Comparing `plan.tierRank == current.tierRank` would match the Upgrade/Switch logic two
   lines below and avoid string equality.
   *Fix:* optional.

10. **nit — favorites cards no longer show the game's short description.** The old card showed
    `shortDescription`; the shared cover card has no description. No test or flow check asserts
    it, and the spec chose the cover card. Mention it in the review notes so the loss is
    deliberate.

11. **nit — `play.html:16`: a null start time would print "Started null UTC".** If `startedAt`
    were ever null, `#temporals.format(null, …)` returns null and the string concatenation
    prints the word "null". Subscription always sends it, so this is low risk.
    *Fix:* `th:if="${playSession.startedAt != null}"` on the paragraph.

12. **nit — `favorites.html:18`, `history.html:20`, `profiles.html:24`: some standalone links
    are smaller than 44px.** "Browse games" and "Manage profiles" stand alone in their own
    paragraphs, so the 44px target rule applies to them. Run 35 made its standalone breadcrumb
    links 44px tall.
    *Fix:* add a small rule such as `.gf-empty a, .gf-picker > p a { display: inline-flex;
    min-height: 44px; align-items: center; }`.

13. **nit — `account.html:20-167`: the sections inside `div.gf-account` are not indented one
    level deeper.** The nesting is correct but hard to see when reading on camera.

14. **nit — `gameflix.css:968-978`: the "Narrow pages" width differs from DESIGN.md without a
    decision.** DESIGN.md says "other forms: a single centered panel, 440px wide". Checkout,
    payment and cancel now use 640px. spec.md chose this, but no decision was logged. Record it in
    `DECISION_LOG.md`, or say why in the CSS comment.

15. **nit — `account.html:91`: the visible heading changed without a decision.** "Active
    sessions" became "Sessions". The words survive in the new first line, so
    `SessionsPagesWebTest` still passes (A-1). DESIGN.md rule 2 asks for a logged decision when
    visible wording changes, so it may be worth a one-line `DECISION_LOG.md` entry.

## Tests
The new tests are good quality:
- They are specific: they parse tags and classes rather than matching loose substrings.
- They check what should be absent (no link to `/games/6`, no "Current plan" on the other
  panels, no `<img>` when Catalog is down).
- Each has the Rule / Sends / Expects Javadoc.

Gaps:
- no 404 case for `playCover` (finding 8);
- no unit test of `joinNames` with one name or an empty list (an empty list gives
  "Includes  games" with two spaces, which cannot happen while there are plans);
- no check that `.gf-details` on the game page is unchanged (finding 1).

## Fixes (Claude Code, after the review)
1. **`.gf-details` clash:** the new selectors no longer name `.gf-details`; the account's list
   uses `gf-summary`, so run 35's game page is unchanged.
2. **Account tables:** each table sits in `div.gf-table-scroll`, which scrolls on its own; the
   Sessions panel spans both columns (`gf-account-wide`); the panel no longer scrolls.
3. **Heading order:** favorites and history have a visually-hidden `h2` before the grid.
4. **Panel headings:** `.gf-panel h2` 26px, `.gf-panel h3` 20px.
5. **`PlayedGame.tierRequired()`:** removed; spec, walkthrough and A-4 updated.
- **Nits fixed:** "Last played" looks the same on gone cards (`gf-note`); `playCover`'s Javadoc
  and catch name cover the 404; no "Started" line without a start time; D-127 records the
  "Sessions" heading and the 640px width. **Left:** the gone card's hover lift (harmless, run
  37 polish), name versus tier comparison (works), short descriptions on favorites (the card
  design has none), 44px plain text links (DESIGN.md applies the rule to buttons and controls),
  indentation inside `gf-account`, a 404 cover test (the catch is the same branch).
