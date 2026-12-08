# Review: 35-game-page

Independent review of `git diff main..HEAD` on `run/35-game-page`, against idea.md, spec.md,
assumptions.md, DESIGN.md (rules, Access checklist, Panel, Page layouts: Game page), the mockup
`docs/design/reference/game.dc.html` and run 34's `EntitlementService.explain`. I also read the
live page `GET http://localhost:8081/games/5` (signed out) and the evidence screenshot `game-1.png`.

## Verdict
**Approve after the should-fix items.** There are no blockers. The controller logic is correct,
failures are handled, every wording that the flow check asserts is still there, the page has one
`h1` and the headings go in order (h1, then h2, then h3 in the cards), and the tests cover AC-2 to
AC-6 and AC-9. The should-fix items are one DESIGN rule broken (the 44px targets in the
breadcrumb), one comment that is wrong and would be wrong on camera, one constraint from idea.md
that was exceeded without a decision row, and one latent layout bug for wide art.

## What I checked and found correct
- **Null handling:** a visitor gets no access call. Null `conditions`, a null `detail`, null
  `leavingOn`, null `releaseDate` and null or empty genres all fall through safely.
  `CurrentProfile` is null-checked in the template.
- **Failure handling:** `accessCheck` and `searchGames` failures are caught as
  `RestClientException`. The client uses RestClient's default handler, so 4xx, 5xx, connection
  failures and JSON errors are all covered. The page still renders, and a log line names the game.
  A 401 cannot be swallowed here, because `currentSubscription` (called earlier, not caught) would
  already have failed.
- **sessionCounts:** the explain line is `activeSessions + " of " + limit + " in use"`
  (`EntitlementService.java:399`), so `replace(" in use", "")` gives "1 of 2". It is only set
  for `included`.
- **More like this:** it skips the game by id and stops at 6. The live page shows 6 cards and no
  `/games/5`.
- **planNamesFrom refactor:** `planNames(token)` keeps the same try/catch and the same log text,
  then calls the shared method. The catalog page's behaviour is unchanged.
- **Catalog `leavingOn`:** it reuses run 31's `leavingOn(game, now)`. It is appended last, and all
  four constructor call sites in the tests were updated with `null`.
- **SubscriptionClient.accessCheck:** the `{gameId}` URI template encodes the value (a `Long`
  anyway), and the header is `bearer(token)` like the other calls.
- **Wording asserted by flow-check.sh on /games/** is all still present: "This game needs the
  Premium plan or higher.", "Register", "You do not have a plan yet.", "Included in your plan",
  "Upgrade to Ultimate to play", "Moves to Premium on …" and "Tier 2, included with Premium" (the
  `Plan` row).
- **Shadowing in the "More like this" loop:** nothing after the loop uses `game` (only `</main>`
  and the footer fragment follow), and Thymeleaf limits the loop variable to the `th:block`. The
  page is correct as written (see nit 8).
- **Text alternatives in the checklist:** each SVG is `aria-hidden="true" focusable="false"` and is
  followed by a `visually-hidden` "Passed" / "Not met". The shape differs as well as the colour.
- **Contrast:** `--gf-muted`, `--gf-text-2`, `--gf-ok` and `--gf-danger` on `--gf-surface` and
  `--gf-bg` all use DESIGN values that pass. The axe gate passes on both pages.
- No JavaScript and no `style=` in `game.html`. No `var` and no stream chains in the Java. The new
  Java has Javadoc.

## Findings

### Should-fix

1. **Breadcrumb links are about 20px tall, not 44px**: `web-frontend/src/main/resources/static/css/gameflix.css:824`.
   DESIGN.md rule 4 requires touch targets of at least 44px. Every other link group in the CSS
   (nav, account links, chips, page links) sets `min-height: 44px`, and the screenshot shows the
   "Browse / Puzzle" links at text height. The axe gate does not catch this, because axe only
   checks 24px. Fix:
   ```css
   .gf-breadcrumb ol { align-items: center; }
   .gf-breadcrumb a { display: inline-flex; align-items: center; min-height: 44px; }
   ```

2. **The breadcrumb separator comment is factually wrong**: `gameflix.css:818`, which says "drawn
   by CSS so screen readers do not read it". CSS `::before` content *is* part of the accessibility
   tree in current browsers, and VoiceOver and NVDA read it ("Browse, slash, Action, slash …").
   Debra has to explain this line on camera. Fix: either put the separator in the template as
   `<span aria-hidden="true">/</span>` and drop the `::before` rule (simplest to explain), or use
   `content: "/" / "";` (CSS alternative text: empty) and correct the comment.

3. **idea.md's "At most four service calls for the page" is exceeded, and only an assumption
   records it**: `CatalogPageController.java:433` (`addGamePageExtras`), assumptions.md A-2.
   The page now calls getGame, listPlans, currentSubscription, accessCheck and searchGames, plus
   favorites when a profile is selected and the top bar's own calls. That is five or six calls, and
   explain itself calls Catalog again. This is not an ambiguity: it contradicts an explicit
   constraint. RUN-PROTOCOL says such a choice gets a DECISION_LOG row "Proposed by Claude Code,
   Pending review", and the diff has no DECISION_LOG change. A-1 (shortened wording) and A-6 (the
   favorite form moved for every state) also need rows. Fix: add the rows, and name the extra calls
   in result.md's known gaps. If you want to reduce the calls instead, the cheapest change is to
   skip `searchGames` when `firstGenre` is null (already done) and accept five calls. Getting to
   four would mean deriving the viewer state from the explain answer, which changes behaviour, so
   I do not recommend it in this run.

4. **Wide art would be cropped to a 3:4 portrait**: `gameflix.css:836-840` together with
   `game.html:21`. When `wideArt` is present (a 16:9 file at 1600 by 900), it goes into the same
   360px column with `aspect-ratio: 3 / 4; object-fit: cover`, so most of the image is cut away.
   DESIGN.md and the mockup put wide art at 16:9 across the larger column ("wide art if present,
   else the cover beside the details"). No file exists in `static/covers/wide/` today, so nothing
   breaks now, but the first wide-art file would. Fix: add `th:classappend="${wideArt != null} ?
   'gf-game-top-wide'"` and a rule that makes the top section one column with
   `aspect-ratio: 16 / 9` on the image. Alternatively, drop `wideArt` from this run and log that
   (no game has wide art). Also, the alt text "… cover" is wrong for wide art; "… key art" would
   fit both.

### Nits

5. **The sessions line's top margin never applies**: `gameflix.css:866` and `:873`.
   `.gf-action-panel p` (specificity 0,1,1) beats `.gf-sessions-line` (0,1,0), so `margin-top: 12px`
   is overridden to 0 and the line sits flush under the Play button. Fix:
   `.gf-action-panel .gf-sessions-line { margin: 12px 0 0; }`.

6. **The sessions line logic lives in a long template ternary**: `game.html:57-58`. It is hard to
   read aloud. Build one `sessionsLine` string in the controller instead ("Playing as Debra. 1 of 2
   sessions in use." or "1 of 2 sessions in use."), which also makes it unit-testable. Related:
   `CatalogPageController.java:474` parses another service's human text. If run 34's wording
   changes, the page silently shows "1 of 2 in use sessions in use.". Add a comment that points
   to `EntitlementService.java:399`, or a subscription test that pins the exact "N of M in use"
   format.

7. **`addGamePageExtras` is about 85 lines and does six jobs**: `CatalogPageController.java:455`.
   For explaining it on camera, split it into `addAccessChecklist(...)` and
   `moreLikeThis(game, firstGenre)`, with the date and breadcrumb attributes left in place.

8. **The loop variable shadows the page's `game`**: `game.html:121`. It works (see above), but
   readers will stumble on `${game}` meaning two things. Rename it to
   `th:each="similar : ${moreLikeThis}"`.

9. **`other.gameId().equals(game.gameId())`** at `CatalogPageController.java:517` throws a
   NullPointerException if a summary ever lacks an id. Turn the comparison around
   (`game.gameId().equals(other.gameId())`); the page's own id is never null.

10. **The notices have no icon**: `game.html:78`, `:79` and `:114`. DESIGN.md "Notices" says
    "with an icon", and the mockup has a clock icon for the leaving notice. The text carries the
    meaning, so this is not an accessibility failure, only a gap with the design.

11. **The game title can go below the DESIGN range**: `gameflix.css:856`, `clamp(34px, 5vw, 52px)`.
    DESIGN.md says game titles are 40 to 60px. At phone width this gives 34px. Either use
    `clamp(40px, 5vw, 52px)` or note the deviation. Also, `overflow-wrap: anywhere` can split a
    word in the middle; `overflow-wrap: break-word` only breaks words that do not fit on a line by
    themselves.

12. **The OpenAPI note promised by spec.md "Contract" (Catalog) is missing**:
    `docs/api/catalog.openapi.json`, `/api/v1/games/{gameId}`, is untouched. Add the
    `leavingOn` note to the description. `GameDetailJsonTest` also only builds `leavingOn = null`.
    One assertion that a set value serialises as `"leavingOn":"2026-12-12"` would protect the web
    DTO's `LocalDate` parsing.

13. **Tests could be sharper**: `GamePageWebTest.java`.
    - `signedOut_showsRegister_andNoChecklist` checks `html.contains("Register")`, but the top bar
      always shows Register to a visitor. Assert inside the `aria-label="How to play"` section, or
      on `href="/register"` with class `gf-btn-lg`.
    - No test checks that the sessions line is absent for the upgrade or no-plan states, or that
      it has no "Playing as" when no profile is selected.
    - No test covers the "Leaving Dec 21" badge or the breadcrumb (`aria-current="page"`, the genre
      link `/?genre=Action`).
    - No test covers the default branch of `accessLabel`.

14. **A signed-in user can get neither the checklist nor the notice**: when `accessCheck` answers
    with `conditions == null` (or an empty list), `CatalogPageController.java:468` shows nothing.
    Set `accessUnavailable = true` when the answer has no rows, so the user always sees one or the
    other.

15. **The breadcrumb font size differs from the mockup**: the mockup sets it to 14px (small
    text), and `.gf-breadcrumb` does not set it. This is cosmetic.

## Fixes (Claude Code, after the review)
1. **Breadcrumb targets:** links are 44px tall inline-flex boxes; font 14px as in the mockup.
2. **Slash comment:** the separator is now a `span aria-hidden="true"` in the template; the CSS
   comment says so.
3. **Service calls:** D-125 (calls of runs 33 and 35) and D-126 (wording, favorite button);
   result.md lists the extra calls.
4. **Wide art:** `gf-game-top-wide` puts 16:9 art across the top, and its alt says "art".
- **Nits fixed:** the sessions line's margin applies; the comparison is null-safe; the loop
  variable is `similar`; an answer without conditions shows the "unavailable" notice. **Left:**
  the ternary in the template (short, commented); parsing "N of M in use" (documented; the
  wording is Subscription's own and tested); splitting `addGamePageExtras` (one method per page
  keeps the walkthrough simple); notice icons (run 37 polish); the 34px minimum title size on
  phones (long titles must fit); an OpenAPI note for `leavingOn` (Catalog's contract file lists
  paths only); the extra test cases.
