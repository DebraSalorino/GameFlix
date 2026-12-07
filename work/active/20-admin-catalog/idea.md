# Administrator: games and tier schedules

## Goal
Let an administrator manage the catalog and tier schedules (REQ-ADM-001 to 003, 007 to 016).
SPEC-R2 sections 6.6 and 8.3.

## Who it is for
The seeded administrator (`admin@gameflix.test`).

## Behavior
All under `/api/v1/admin/`, ADMIN only; a USER token gets 403 on every one. Each change writes
an audit row with before and after values.
- `POST /api/v1/admin/games` with title "Frost Harbor", slug `frost-harbor`, descriptions,
  publisher, developer, releaseDate, coverImage, genres `["Puzzle"]`, permittedRegions
  `["US","EU"]`, licenseStart, licenseEnd, `initialTier` 2 → 201, status DRAFT, one schedule
  entry effective now. It is not in the public catalog.
- `POST .../games/{id}/status` `{"status":"PUBLISHED"}` → it appears in `GET /api/v1/games`.
  `ARCHIVED` → it disappears.
- `PUT .../games/{id}` changing the title → 200; audit before `{"title":"Frost Harbor"}`,
  after `{"title":"Frost Harbour"}`.
- `POST .../games/{id}/delist` → `license_end` = now; the game leaves the public catalog and
  new play requests get LICENSE_EXPIRED (after the cache expires).
- `POST .../games/{id}/tier-schedule` `{"tierRank":1,"effectiveFrom":"2027-01-15T00:00:00Z"}`
  → 201. `PUT` or `DELETE /api/v1/admin/tier-schedule/{entryId}` works while it is in the
  future.
- Failure cases: duplicate slug → 409 `{"message":"That slug is already in use"}`;
  `licenseEnd` before `licenseStart` → 400; `effectiveFrom` in the past → 400; editing an entry
  already in effect → 409 `{"message":"A tier change that has taken effect cannot be changed"}`;
  `DELETE .../games/{id}` → 405
  `{"message":"Games cannot be deleted. Archive the game instead."}`.
- `GET .../games` lists every game in every status; `GET .../games/{id}` includes its schedule.
- Pages: "Admin" in the navigation for an administrator; `/admin`, `/admin/games`,
  `/admin/games/new`, `/admin/games/{id}` with the edit form, Publish, Archive, Delist and the
  tier schedule. Any other user gets the 404 page.

## Out of scope
Account administration (run 21). The audit page (run 22). The `company` table, hero image,
age ratings, trailer (D-78).

## Constraints
The path is already restricted (E-7). Validation with Bean Validation on request records.
Slugs match `^[a-z0-9]+(-[a-z0-9]+)*$`. No hard delete exists in the repository use.

## Depends on
03-audit-and-correlation, 11-tier-schedule.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests: create is DRAFT with one entry; publish, archive and delist change
   visibility; an effective entry cannot be changed; a future one can.
3. Tests for each failure case above, including the 405.
4. A web-slice test proves every admin endpoint is 403 for USER.
5. A test proves an update writes one audit row holding only the changed fields.
6. A frontend test proves `/admin/games` is the 404 page for a USER and the list for an ADMIN.
7. `flow-check.sh` gains: sign in as the administrator, create and publish a game, find it
   in the public catalog, archive it.
