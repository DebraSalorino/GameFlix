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
5. **Non-administrators get the ordinary 404 page** on every `/admin` page, also for POSTs, by
   throwing the same `HttpClientErrorException` NOT_FOUND that a missing page produces.
6. **`AdminPageController` also takes the `Clock`** (beyond the contract's three parameters) to tell
   which tier entries are still in the future.
7. **Form date-times are entered and shown in UTC** (`datetime-local`, labelled "UTC").
8. **The navigation's "Admin" link** costs one more Auth call per signed-in page (`ProfileCheck.isAdmin`;
   TD-19 updated).
9. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 1 of
   7 before the code).
