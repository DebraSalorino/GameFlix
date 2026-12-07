# Assumptions: 20-admin-catalog

1. **One request record for create and edit** (`AdminGameRequest`); `initialTier` is required only
   when creating (400 "Choose an initial tier") and ignored when editing. (D-100)
2. **"Newest first" for the admin list means the highest id first** (the most recently created).
3. **The audit row of an edit holds only changed fields**, compared as plain values (dates as text,
   genres and regions as sorted lists); no change → no row. Status changes, delisting and tier
   changes have their own actions (GAME_STATUS_CHANGED, GAME_DELISTED, TIER_ENTRY_ADDED /
   CHANGED / DELETED). (D-100)
4. **An entry "in effect" is one whose `effectiveFrom` is not after now**; it can be neither changed
   nor removed, and a new or changed entry must start after now.
5. **Non-administrators get the ordinary 404 page** on every `/admin` page, also for POSTs and
   malformed requests, by throwing the same `HttpClientErrorException` NOT_FOUND that a missing page
   produces. After the review this check lives in `AdminInterceptor`, which runs before Spring reads
   the parameters.
6. **`AdminPageController` takes the `Clock`** to tell which tier entries are still in the future
   (and, after the review, no longer `AuthClient`).
7. **Form date-times are entered and shown in UTC** (`datetime-local`, labelled "UTC").
8. **The navigation's "Admin" link** costs one more Auth call per signed-in page (`ProfileCheck.isAdmin`;
   TD-19 updated).
9. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 1 of
   7 before the code).
10. **Flow-check change to run 19's cache check (found while verifying run 20).** Two back-to-back
    flow-check runs failed once at "Kid deleted" with 503: Auth logged `ResourceAccessException`
    calling Catalog after the cache check had stopped and restarted catalog-service. The check now
    *pauses* the container (`docker compose pause`/`unpause`): Catalog answers nothing while paused
    (proved by the health call timing out) but never restarts. Two back-to-back runs then passed with
    no Catalog restart in Docker's events. The checks keep their meaning; their labels changed
    ("paused", "unreachable", "answers again"), and run 19's acceptance script now looks for the pause.
    The exact cause of the 503 after a restart was not pinned down; it is recorded in KNOWN_LIMITATIONS.
11. **After the review:** every changing method of `AdminGameService` is `@Transactional` (change and
    audit row together); delisting a game whose license has not started is 409 ("Archive the game
    instead"); games are saved with `saveAndFlush` so a slug race is 409; Delist needs a ticked
    confirmation box. Test fixtures changed only to stub and capture `saveAndFlush` as they did
    `save` (`AdminGameServiceTest`), and `createPost` gained a `licenseEnd` parameter.
