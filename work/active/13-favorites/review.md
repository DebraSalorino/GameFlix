# Review: 13-favorites

An independent review of `git diff main...HEAD` (branch `run/13-favorites`, head 6ab72a7). I
checked it against `spec.md` (contract, AC-1 to AC-5), `idea.md`, `assumptions.md`, SPEC-R2
6.2, 8.2 and 8.4, D-92, E-1 and E-2, `docs/architecture.md` and `docs/conventions.md`.

What I ran:
- `work/active/13-favorites/acceptance.sh`: 9 passed, 0 failed, 0 skipped.
- `catalog-service` `./mvnw -B -q verify` (through `scripts/with-env.sh catalog`): exit 0.
- `web-frontend` `./mvnw -B -q verify`: exit 0.
- About 14 requests to 8081 with a throwaway account (`rev*@example.com`, one profile from
  sign-in). I added a favorite, viewed `/favorites`, sent four `returnTo` probes and tried to add
  unknown game 999999.

The running Catalog container is healthy with `ddl-auto=validate`. Hibernate maps the
`@Embeddable record Key` as the `@EmbeddedId`, and the derived query
`findByUserIdAndIdProfileIdOrderByCreatedAtDesc` works against the real V4 table. V4 and
`catalog-service/schema.sql` match. Games are never deleted (SPEC-R2: 405 on delete), so
`fk_favorite_game` cannot block anything.

**Blockers: none.**

## Findings

1. **should-fix: a favorites-call failure now breaks the whole catalog and game pages.**
   `web-frontend/src/main/java/com/gameflix/web/CatalogPageController.java:202`.
   `addFavoriteModel` catches only `HttpClientErrorException.Conflict`. Any other failure of
   `listFavorites` reaches `ServiceErrorHandler`:
   - a 5xx or timeout gives the 503 error page;
   - another 4xx gives a 502 "Something went wrong";
   - a 401 redirects to `/login?expired`.

   This happens on `/` and `/games/{id}` for every signed-in user. Before this run, a signed-in
   user could browse even when something beside search failed, and `ProfileCheck.selectedProfile`
   follows the stated rule that "the navigation bar must never break a page". The favorite
   buttons are extras of the same kind, yet one fault in the favorites endpoint (a bug, or the
   table missing after a bad migration) now takes browsing down. SPEC.md section 8 ("any 5xx →
   error.html") permits this literally, but nothing chose it on purpose. D-92 says only "no
   buttons on a 409".

   Fix: catch `RestClientException` there too, log it and show no buttons. Or record the choice
   in D-92 and add a test for it. No test covers a 5xx from `listFavorites` on the home page.

2. **should-fix: the greyed-out favorites card fails text contrast, including its live Remove
   button.** `web-frontend/src/main/resources/templates/favorites.html:14`. `opacity-50` covers
   the whole `<article>`. That includes:
   - the "No longer available" text, which is `text-muted` `#6c757d`, about `#b6babe` after
     blending: roughly 2:1 against white, where 4.5:1 is needed;
   - the title and description;
   - the "Remove" button, which still works.

   The WCAG exception for inactive components does not apply to an active button or to the
   message itself. The accessibility CI gate scans public pages only (D-77), so it will not catch
   this.

   Fix: grey only the cover image (or add a muted border or background), and keep the text and
   the button at full opacity.

3. **should-fix: the account check in `remove` has no test.**
   `catalog-service/src/main/java/com/gameflix/catalog/FavoriteService.java:112`.
   `&& found.get().getUserId().equals(user.userId())` is marked `// SECURITY:`, but no test
   proves it. `remove_deletesOnlyThisProfilesRow` only varies the profile id. Deleting the
   `userId` condition leaves every test green. The `list` filter does have a test
   (`list_queriesByUserAndProfile`). Add one Mockito test: a row (40, 3) owned by another
   `userId` must survive `remove(CALLER, 3)`.

4. **nit: `safeReturnTo` lets control characters and URI-template braces through.**
   `web-frontend/src/main/java/com/gameflix/web/FavoritePageController.java:114`.

   Live probes on `POST /favorites/9/remove`:

   | `returnTo` sent | `Location` returned |
   |---|---|
   | `/%09/evil.example` | `http://localhost:8081/<TAB>/evil.example` |
   | `/%0d%0a/evil.example` | `http://localhost:8081/  /evil.example` (Tomcat turns CR/LF into spaces, so no header injection) |
   | `/%2F%2Fevil.example` | `/favorites` (correctly refused) |
   | `/{gameId}x` | `http://localhost:8081/9x` |

   The tab case is safe today only because Tomcat writes an absolute `Location`. A browser
   strips the tab and stays on localhost. With relative redirects (for example behind a proxy,
   or a changed Tomcat setting), `/\t/evil.example` becomes `//evil.example`, which is an open
   redirect.

   Spring's `redirect:` also expands `{name}` from the path variables (shown by the last row), so
   a stray `{unknown}` most likely gives a 500 error page.

   Fix: also reject any character below 0x20 and `{`, or build the redirect with
   `RedirectView` and `setExpandUriTemplateVariables(false)`. Tests cover only `//evil` and
   `https://evil`. Add the backslash case and the tab case.

5. **nit: the game page's favorite buttons do not name the game for screen readers.**
   `web-frontend/src/main/resources/templates/game.html:18,22`. The spec's contract says "button
   text names the game for screen readers". The cards in `index.html` do this with a
   `visually-hidden` span, but `game.html` does not. The page's `<h1>` gives the context, so the
   impact is small, but it departs from the contract.

6. **nit: adding a game that just left the catalog shows a generic 404 page.**
   `FavoritePageController.java:77`. A 404 from `addFavorite` reaches
   `ServiceErrorHandler.handleNotFound`, which shows "We could not find that page." (I confirmed
   this live with game 999999.) It is harmless, but it is a confusing message for a button
   click. Redirecting to `returnTo`, or to the game page, with a notice would be kinder. The spec
   does not say what should happen, so this is optional.

7. **nit: `list` makes one game query per favorite.** `FavoriteService.java:59`. Each favorite
   runs `gameRepository.findById`, which also loads the EAGER genres, regions and schedule. That
   is N+1 per page view, and it runs on every signed-in catalog and game page (TD-20 covers only
   the extra HTTP call). One `findAllById(ids)` and a map would make it one query. The "missing
   game" branch (line 61) cannot happen while the foreign key holds and games are never deleted.
   That is fine as a guard.

8. **nit: the race guard is untested, and `add` sends three statements.**
   `FavoriteService.java:92-98`. The steps are `existsById`, then `save`, and `save` calls
   `merge` because the id is assigned, so it first SELECTs again. The
   `DataIntegrityViolationException` catch most likely works: open-in-view is false, each
   repository call has its own transaction, and Spring translates the commit-time constraint
   violation. But no test exercises it, and the comment states it as fact. Either test it or say
   "best effort" in the comment. Also, `existsById` filters on the key only, not on `user_id`,
   which differs a little from D-92's "every query filters on the token's sub". It cannot be
   exploited because Auth issues profile ids that are globally unique and signs them.

9. **nit: the test count in the records is wrong.** `docs/VERIFICATION.md` (run 13 row) says
   `FavoriteServiceTest (12)`, but the file has 11 `@Test` methods. The other counts (10, 11, 5
   and 6) are correct.

10. **nit: the live acceptance check would pass without the feature.**
    `work/active/13-favorites/acceptance.sh` `check_live_no_token`. It expects 401 for
    `GET /api/v1/favorites` without a token. Catalog's security chain most likely returns 401 for
    any protected path, even one that does not exist, so this check would pass before the code
    existed. The JUnit security tests cover the real behaviour, so this matters only for how much
    the check proves.

## Checked, no finding
- **Cross-account access.** `profileId` and `sub` come only from the signed token through
  `CurrentUser` (E-1). `list` filters on both. `remove` checks `user_id` (but see 3). There is
  no other way to supply another account's profile id.
- **409 handler and access levels.** The 409 handler and message match SPEC-R2 6.2. A SERVICE
  token gets 403, no token gets 401, and ADMIN is allowed (tests exist).
- **Records.** D-92 (Pending review), TD-20, CHANGELOG, the removed KNOWN_LIMITATIONS row,
  `docs/walkthroughs/favorites.md` and `schema.sql` are present and accurate.
- **CSRF.** The new POST forms rely on `SameSite=Strict` on the token cookie, like the existing
  forms. That is consistent.
- **Flow check.** `check_favorites` cannot pass falsely:
  - an empty `EMBER_ID` gives a 404 or 405, not the expected 302;
  - the 302 targets are checked exactly;
  - the list and the empty-state text are both checked after the actions.
- **Existing tests.** No existing test or fixture was changed or weakened. Only new test files
  were added. Their comments follow Rule, Sends and Expects.
- **Navigation and templates.** The "Favorites" link appears only when signed in. The templates
  use landmarks and no JavaScript, the inputs are hidden fields, and the card buttons have names
  that include the game.

## Resolution (by the builder, after the review)
1. Fixed: any `RestClientException` from `listFavorites` is logged and the page shows no buttons.
   Test `home_whenFavoritesFail_stillShowsTheCatalog`. D-92 updated.
2. Fixed: only the cover is greyed (`opacity-50`); the card gets a muted border and light
   background; the text and Remove button keep full contrast.
3. Fixed: test `remove_leavesAnotherAccountsRow`.
4. Fixed: `safeReturnTo` also refuses control characters, DEL, backslash and braces. Test
   `addFavorite_trickyReturnTo_goesToFavorites`.
5. Fixed: the game page's buttons name the game for screen readers.
6. Fixed: a 404 on add goes back to `returnTo`.
7. Kept; recorded in TD-20 (one query per favorite).
8. Comment says "best effort"; the repeated-add path is tested, the race itself is not.
9. Fixed with the new test (`FavoriteServiceTest` now 12); other counts updated.
10. Noted: the live 401 check proves little; the security slice test proves the behaviour.
