# Review: 20-admin-catalog

Independent review of `git diff main...HEAD` on `run/20-admin-catalog` (HEAD 52e2c76), checked
against spec.md (contract, AC-1 to AC-7), idea.md, assumptions.md, SPEC-R2 3.2 / 6.6 / 8.3 / 8.4,
D-100, rules E-2 / E-7, docs/architecture.md and docs/conventions.md.

What I ran:
- `work/active/20-admin-catalog/acceptance.sh`: 15 passed, 0 failed, 0 skipped.
- `./mvnw -q test` in catalog-service and web-frontend: both pass (AdminGameServiceTest 26,
  AdminGameControllerSecurityTest 12, AdminPagesWebTest 13, ProfileCheckTest 11).
- Live checks with a throwaway USER account: `/admin/games` shows the 404 page, and the navigation
  has no "Admin" link. Malformed POSTs return 400 (finding 6).
- Read-only SQL: catalog `audit_log` and `tier_schedule`. No tier-schedule add, change or delete
  has ever been run against the real database; only flow-check games exist.
- I could not sign in as the administrator, so I made no admin request against the live stack.

## Findings

### 1. blocker: deleting a tier entry probably deletes nothing, but still answers 204 and writes an audit row
`catalog-service/src/main/java/com/gameflix/catalog/AdminGameService.java:266-276`, with
`Game.java:111` (`@OneToMany(mappedBy="game", cascade = CascadeType.ALL, fetch = EAGER)`).

`AdminGameService` has no `@Transactional`. As a result, `tierScheduleEntryRepository.delete(entry)`
runs in its own transaction (SimpleJpaRepository):
1. `em.find(TierScheduleEntry, id)` loads the entry.
2. Through its EAGER `@ManyToOne` it also loads the managed `Game`.
3. The game's EAGER `tierSchedule` set is loaded too, and it holds that same managed entry.
4. `em.remove` marks the entry DELETED.

At commit, Hibernate's flush cascades PERSIST_ON_FLUSH from every managed entity across its
cascade-PERSIST collections (`AbstractFlushingEventListener.prepareEntityFlushes`). That cascade
reaches the DELETED entry in `game.tierSchedule`. In Hibernate 7.4.5 (the version this project
uses), `DefaultPersistEventListener.persist` handles a DELETED entity with
`case DELETED: entityEntry.setStatus(MANAGED); ... actionQueue.unScheduleDeletion(...)`. In other
words, it cancels the delete. I checked this in `hibernate-core-7.4.5.Final-sources.jar`, lines
93-98.

The `entry.getGame().removeTierEntry(entry)` call at line 273 does not help. It changes the
detached graph from the earlier `findById`, not the copy in the persistence context that `delete()`
opens.

Why it matters:
- REQ-ADM-016 / AC-2 ("delete a future one") would not work, but the page says "Tier schedule saved".
- The audit log would record a TIER_ENTRY_DELETED that never happened.

The tests cannot catch this. `deleteTierEntry_future_isRemovedAndAudited` is a Mockito test that
only checks that `delete` was called. Neither flow-check nor acceptance.sh touches the tier schedule.

I worked this out from the Hibernate source and did not run it, because I cannot get an admin token.
To confirm: add a future entry, DELETE it, then `SELECT` from `catalog.tier_schedule`.

Fix (simple to explain): make the method `@Transactional`, load the game, remove the entry from the
managed `game.getTierSchedule()` (the same instance inside one transaction), then delete it.
Alternatively, add `orphanRemoval = true` and only remove the entry from the collection. Then add one
live check that the row is gone: a flow-check step or an integration test.

### 2. should-fix: no admin change is atomic with its audit row
`AdminGameService.java:120/125, 153/166, 184/185, 203/204, 228, 254, 274/275`.

Each `save` and the following `auditService.record` run in separate transactions, because the class
has no `@Transactional`. If the audit insert fails, the game change is already committed. The
client then gets a 500 even though the change happened, and the change has no audit row.

SPEC-R2 3.2 / 6.6 say "every change is audited". `PlayHistoryService` already uses `@Transactional`,
so the project has the pattern. Putting `@Transactional` on the mutating methods also gives the fix
for finding 1 the single persistence context it needs.

### 3. should-fix: a test for an accepted run was changed, and no decision records it
`scripts/flow-check.sh:311-337`, `work/done/19-cache-and-overrides/acceptance.sh:114-122`,
`docs/KNOWN_LIMITATIONS.md` (new row).

Run 19's accepted spec AC-4 and idea "Done when" 4 say "stop `catalog-service` ... start the service
again". This run replaces that with `docker compose pause`, which tests something different:
- A paused container still completes the TCP handshake, so Subscription sees a read timeout instead
  of connection refused.
- Nothing restarts.

The reason given is a real, unexplained defect: after Catalog restarts, Auth gets 503 on a profile
delete. The test was changed to avoid that defect instead of finding its cause. The change appears
only in assumptions.md item 10 and KNOWN_LIMITATIONS. It has no DECISION_LOG row (D-100 does not
mention it), and CLAUDE.md says "Never undo an accepted one silently".

This needs its own Pending-review decision for Debra. Ideally there should also be a follow-up item
to find out why Auth fails after a Catalog restart (stale pooled connection or DNS caching are
likely).

### 4. should-fix: a nested ternary in a template breaks the house rule
`web-frontend/src/main/resources/templates/admin/fields.html:11`.

The label text is a five-level nested ternary
(`field == 'title' ? 'Title' : (field == 'slug' ? ... )`). docs/conventions.md:31 says "no nested
ternaries", and Debra has to explain it on camera.

Fix: write the six text inputs out one by one, the way `longDescription`, `releaseDate` and the
license fields already are. The alternative is a `labels` map in the model.

### 5. should-fix: a bad date is always shown under "License start"
`web-frontend/src/main/java/com/gameflix/web/AdminPageController.java:145-146, 193-195`.

Both catch blocks put the `IllegalArgumentException` message under `licenseStart`, even when
`licenseEnd` is the field that failed. The message names "licenseEnd", but `is-invalid` and
`aria-describedby` point at the wrong input. SPEC-R2 8.4 asks for field-level errors.

Also, `bodyFrom` stops at the first bad date, so two bad dates show one error.

Fix: throw something that carries the field name, or check each date separately.

### 6. nit: non-admins get a 400 page, not the 404 page, on malformed admin requests
`AdminPageController.java:208, 244, 269, 292` and `GET /admin/games/{gameId}`.

Spring binds `@RequestParam int tierRank`, `@RequestParam String status`, `@RequestParam Long gameId`
and the `{gameId}` path variable before the handler, and so before `requireAdmin`, runs. I checked
live:
- A signed-in USER gets "Bad Request" for `POST /admin/games/1/status` with no `status`.
- The same for `tierRank=abc`.
- The same for `GET /admin/games/abc`.
- An anonymous request gets 400 instead of a redirect to `/login`.

This contradicts assumptions.md item 5 ("404 page on every /admin page, also for POSTs") and gives
away that the paths exist. The impact is low; the services still enforce the role.

### 7. nit: delisting can leave a license that ends before it starts
`AdminGameService.java:198-207`, `Game.delist`.

`delist` sets `licenseEnd = now` without checking `licenseStart`. Delisting a game whose license
starts in the future stores `end < start`, which `requireLicenseOrder` refuses everywhere else.
The edit form then shows dates that cannot be saved as they are.

Delisting an already-expired game also moves its end forward to now, and that gets audited.
Consider "end = min(current end, now)" and refusing, or explaining, a future start.

### 8. nit: a slug race gives 500, not 409
`AdminGameService.java:110, 144`.

The `existsBySlug` check followed by a save is check-then-act. Two concurrent creates with the same
slug hit `uk_game_slug`. The resulting `DataIntegrityViolationException` falls through to
`handleEverythingElse`, which answers 500 "Something went wrong". This is unlikely with one admin,
but catching that exception and returning 409 is cheap.

### 9. nit: listing games loads every game and can overflow on a huge page number
`AdminGameService.java:71-82`.

The list method loads every game, then cuts the page with `subList`. This is fine at this scale, but
`page * size` overflows `int` for a very large `page` (for example 2^31-1 with size 50). That gives a
negative `fromIndex`, an `IndexOutOfBoundsException` and a 500. `PageRequest` with
`findAllByOrderByIdDesc(Pageable)` would avoid both problems and match `AuditService.listPage`.

In the web layer, `/admin/games?page=-1` becomes Catalog's 400 and a generic error page.

### 10. nit: the flow check prints false PASS lines when creating the game fails
`scripts/flow-check.sh:594-611`.

If the create step fails, `game_path` is empty and `game_link` becomes `href="/games/"`. Both
"a new game is DRAFT, not public" and "archived game gone from the public catalog" then print PASS.
The total still fails because "creates a game" fails, so the run is not falsely green, but the log
is misleading. Skip or fail those checks when `game_path` is empty.

### 11. nit: the admin password is visible in the process list during the flow check
`scripts/flow-check.sh` (`check_admin_catalog` sign-in).

The script passes the admin password as a command-line argument
(`--data-urlencode "password=$admin_password"`), so anyone who can list processes sees it while curl
runs. It is never printed, so conventions.md is technically met. Feeding it through stdin
(`--data-urlencode password@-`) avoids the exposure.

### 12. nit: stale comments and names from the stop/start version of the cache check
- `scripts/flow-check.sh:311-313` still says "stop this project's catalog-service ... then start the
  service again and wait until it is healthy".
- The variable `CATALOG_STOPPED` (line 46 and others) now means "paused".

### 13. nit: some records do not match what was built
- docs/VERIFICATION.md says `AdminGameServiceTest (24)`, but it has 26 tests.
- spec.md gives `AdminPageController` three constructor parameters; the code has four (the `Clock`).
  assumptions.md item 6 explains this, but the contract table was not updated.

### 14. nit: test gaps around the web admin pages
AdminPagesWebTest proves the 404 only for `GET /admin`, `/admin/games`, `/admin/games/new`,
`/admin/games/7` and `POST .../status`. No test covers:
- the update, delist and tier-schedule POSTs for a USER;
- the update-with-errors re-render;
- the `?tierError` paths.

The catalog side has no test for `size=51` or `page=-1` → 400. The controller comment says Spring
validates these without `@Validated` (true in Spring 6.1+), but nothing proves it.

### 15. nit: accessibility of the tier-schedule rows
`admin/game.html:69, 73`.

Every future row has buttons named just "Change" and "Remove", so a screen-reader list of buttons
cannot tell the rows apart. Add the moment to the button's accessible name with visually hidden
text, for example "Remove tier change from 2027-01-15T00:00".

Also, "Delist" takes effect in one click. Its "confirmation sentence" only explains what happens;
nothing asks for confirmation. That meets the spec's wording, but it is irreversible in practice.

## Checked and found sound
- E-7 / AC-4: `/api/v1/admin/**` refuses all ten endpoints for USER (403) and SERVICE, and returns
  401 without a token (tests plus a live 401).
- The DELETE of a game is 405 with the exact message and touches nothing.
- Validation order matches the contract:
  - create: initialTier, then license order, then genre, then slug;
  - update: 404 first.
- Genre lookup ignores repeated names correctly.
- Audit maps serialise: Jackson 3 writes `Instant` as ISO text, as the real GAME_CREATED rows show.
- Only-changed-fields compares sorted lists and text dates, and writes no row when nothing changed.
- `currentTier` null shows as "none" or "—".
- Every web handler, POSTs included, calls `requireAdmin` before any Catalog call.
- Every service message is shown with `th:text`, so it is escaped.
- UTC parsing and formatting are consistent in both directions.
- Labels, ids, fieldset/legend and landmarks are present, and the admin pages have no `<script>`.
- CSRF relies on SameSite=Strict, as D-49 and SPEC-R2 8.4 require.
- `isAdmin` is computed only for GETs and fails closed. Its extra Auth call is recorded in TD-19.
- No existing test was weakened. The only change to an existing test is run 19's acceptance.sh
  (finding 3).

## Resolution

| # | Outcome |
|---|---|
| 1 | Fixed. `deleteTierEntry` is `@Transactional` and removes the entry from its game's set before deleting it. The unit test now requires both (it accepted either before). The flow check adds a future tier change, removes it, and reads the game's page again to prove it is gone, so the database is checked live. |
| 2 | Fixed. Every changing method of `AdminGameService` is `@Transactional`; `AuditService.record` joins the same transaction. |
| 3 | Fixed. Decision D-101 (Claude Code, pending review) records the change from stop to pause and why; run 19's AC-4 check looks for the pause. |
| 4 | Fixed. The labels come from a `FIELD_LABELS` map in `AdminPageController`; the template loops over it. |
| 5 | Fixed. `dateErrors` checks both license date-times before calling Catalog and puts each message under its own field. Test `createGame_badLicenseEnd_marksLicenseEnd`. |
| 6 | Fixed. The role check moved to `AdminInterceptor`, which runs before parameters are read: a malformed request is 404 for a USER and a redirect to sign in without a cookie. Test `malformedAdminRequests_areStill404OrSignIn`. |
| 7 | Fixed. Delisting a game whose license has not started is 409 "This game's license has not started yet. Archive the game instead." Test `delist_licenseNotStarted_is409`. |
| 8 | Fixed. Games are saved with `saveAndFlush`; a `DataIntegrityViolationException` (the unique slug index) becomes 409. Test `createGame_slugTakenAtTheSameMoment_is409`. |
| 9 | Overflow fixed (long arithmetic gives an empty page). Loading every game for the list is kept: the catalog holds tens of games; recorded in TECH_DEBT. |
| 10 | Fixed. If no game was created, the check records one FAIL and skips the rest. |
| 11 | Fixed. The password reaches curl on standard input (`password@-`). |
| 12 | Fixed. Comment and variable (`CATALOG_PAUSED`) describe the pause. |
| 13 | Fixed. VERIFICATION counts; spec contract (constructor, `AdminInterceptor`). |
| 14 | Fixed. `otherAdminPosts_forUser_are404AndChangeNothing`; `list_sizeOrPageOutOfRange_returns400` (it already answered 400). |
| 15 | Fixed. Each Change/Remove button carries the entry's date for screen readers; Delist needs a ticked confirmation box (`delist_withoutConfirmation_changesNothing`). |
