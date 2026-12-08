# Review: 23-data-export

Reviewer: independent reviewer (Claude Code subagent), 2026-12-07. Scope: `git diff main...HEAD` on
`run/23-data-export` (3 commits, 55 files), against `spec.md`, `idea.md`, `assumptions.md`,
SPEC-R2 3.1, 3.2, 4.6, 8.2, 8.4, D-104, rules E-1/E-7/E-8, `docs/architecture.md`,
`docs/conventions.md` and CLAUDE.md's "Never" list.

## What I ran
- `work/active/23-data-export/acceptance.sh`: 38 passed, 0 failed, 0 skipped.
- Auth `DataExport*`, `SubscriptionClientTest`, `CatalogClientExportTest` (22 tests) and web
  `DataExportPagesWebTest`, `AccountCancelWebTest` (10 tests): all pass.
- Live, through the web form on :8081 with a throwaway USER (`rev23_20660`, user id 93): register,
  sign in, `POST /account/export`, download through `/exports/{token}` (200, attachment, five keys,
  no `password`/hash/version/lock fields, only this user's data), second download 410 with the
  `export-gone` page.
- Concurrency, live against Auth: 5 parallel `GET /api/v1/exports/{token}` → exactly one 200 and
  four 410. The `PESSIMISTIC_WRITE` lock works: `download` is `@Transactional` and is called from
  the controller through the Spring proxy, so the lock is held until commit.
- Audit rows (read-only SQL, user 93 only): `EXPORT_REQUESTED` (after_json only `expiresAt`) and
  `EXPORT_DOWNLOADED`, with actor 93/USER, resource `DATA_EXPORT`/id, source IP and correlation id
  present. No token or hash in any audit row.
- Searched every service's container log for the raw download token: 0 matches. Every new log line
  writes only the exception's class name.

## Checked and found sound
- The export holds no secrets. `accountPart` builds the account field by field. The Catalog
  (`ExportFavorite`, `ExportPlay`) and Subscription (`ExportSubscription`, `InvoiceResponse`,
  `ExportSession`) records copy named fields only, with no entity serialization. Every query is by
  the token's `userId`. `Subscription.plan` is an eager `@ManyToOne`, so `open-in-view=false` does
  not break `getPlan().getName()`.
- Token: 32 `SecureRandom` bytes, Base64URL without padding (43 characters). Only the SHA-256 is
  stored, and the lookup is by indexed hash, so there is no timing oracle. Expiry uses
  `!expiresAt.isAfter(now)`, with a test for the exact boundary. One 410 answers unknown, used and
  expired links.
- `SecurityConfig` permits only `GET /api/v1/exports/*` (one path segment). Nothing else is mapped
  under that path, so the rule opens nothing else.
- The 503 message is fixed text, and nothing is stored when a downstream call fails (verified in
  unit and integration tests).
- The Compose property, V9 and `schema.sql` agree with the contract. The FK has no cascade, which
  matches SPEC-R2 4.6: run 24 must delete exports before anonymizing.
- Referrer leakage: the token page is `/account/export` (no token in its URL), and the file itself
  is an attachment, so no token-bearing page sends a Referer. Only the 410 page carries a token in
  its URL, and that token is dead.
- The CLAUDE.md "Never" list is respected (no email, no Stripe, no secrets, no tag or volume
  changes).

## Findings

1. **should-fix**: `web-frontend/src/main/java/com/gameflix/web/DataExportPageController.java:73`
   (download) and `:60` (link page).
   - **What is wrong:** the web tier has no Spring Security, so its responses carry no
     `Cache-Control`. Auth's own download answer has `Cache-Control: no-cache, no-store`, and
     `X-Content-Type-Options: nosniff` as well. The web pass-through builds a fresh
     `ResponseEntity` and drops all of those. Live headers on `/exports/{token}` were only
     `Content-Disposition`, `Content-Type`, `Content-Length` and `Date`.
   - **Why it matters:** the download holds personal data (email, profiles, invoices, sessions),
     and the link page holds the one-time token. Both may be kept in the browser cache or
     back/forward cache on a shared computer.
   - **Fix:** add `.cacheControl(CacheControl.noStore())` and `X-Content-Type-Options: nosniff` to
     the download. Set `Cache-Control: no-store` on the `account-export` response (for example
     `response.setHeader` in `requestExport`). Add both to `DataExportPagesWebTest`.

2. **should-fix**: `auth-service/src/main/java/com/gameflix/auth/DataExportService.java:107-112`.
   - **What is wrong:** `createExport` has no transaction, so the `data_export` insert and the
     `EXPORT_REQUESTED` audit row commit separately.
   - **Why it matters:** if the audit write fails, an export row exists with no audit record. The
     user also gets a 500 and never sees the token. This breaks the codebase's own rule ("the
     change and its audit row are saved together, or neither is", `AdminAccountService:86`) and
     SPEC-R2 3.2 ("data export requested" is audited). Collecting the data from the two services
     must stay outside the transaction, as it is now.
   - **Fix:** wrap only the save and the audit in a `TransactionTemplate`, or move them into a
     `@Transactional` method on another bean (a self-call would bypass the proxy). Add a unit test
     that the save is not committed when the audit throws, or at least that both happen together.

3. **should-fix (records)**: `DataExportService.java:132-138`, `docs/KNOWN_LIMITATIONS.md`.
   - **What is wrong:** after a download, and after expiry, the full `payload` stays in
     `data_export` indefinitely. Nothing purges it, and the record does not say so.
   - **Why it matters:** this is a second copy of all the user's data (email, invoices, sessions)
     that outlives its purpose. It is only removed when run 24 anonymizes the account.
   - **Fix:** either clear the payload on download and purge expired rows, or record the retention
     as a known limitation. A limitation row is enough for this run.

4. **nit**: `DataExportService.download` (`:124-139`) together with
   `web-frontend/.../AuthClient.java:49`.
   - **What is wrong:** Auth commits `used_at` before the bytes reach the browser. If the web's
     5-second read timeout fires, or the browser connection drops mid-transfer, the link is spent
     and the user gets an error page.
   - **A related case:** `createExport` can take up to about 14 s (2+5 s for each of the two
     downstream calls), longer than the web's 5 s read timeout. The user then sees "cannot reach a
     service" while Auth still stores a usable export and its audit row.
   - **Why it matters:** both are harmless for the demo's tiny payloads, but neither is recorded.
   - **Fix:** add one line to `KNOWN_LIMITATIONS.md` (the remedy is to request a new export).

5. **nit**: `docs/KNOWN_LIMITATIONS.md:24`.
   - **What is wrong:** the "Why deferred" cell for account deletion says "Built in run 24." That
     run is still queued in `work/backlog.md`.
   - **Fix:** say "Queued as run 24."

6. **nit**: `auth-service/src/test/java/com/gameflix/auth/DataExportApiTests.java:141`.
   - **What is wrong:** `.andDo(print())` on the `POST` prints the response, which includes the raw
     `downloadToken`, into the build log.
   - **Why it matters:** it is a test database and a throwaway token, so the risk is small. It
     still contradicts the run's own "never log a token" stance.
   - **Fix:** drop `print()` on that request.

7. **nit**: `web-frontend/src/main/resources/templates/account.html:133-141`.
   - **What is wrong:** SPEC-R2 8.2 lists "Download my data" inside the account page's **Privacy**
     section. The run adds a separate "Your data" section instead. The run's `spec.md` asks for
     this, but SPEC-R2 wins over a run spec, and no assumption or decision records the change.
   - **Fix:** move the form into Privacy, or add an assumption line.

8. **nit**: `auth-service/src/main/java/com/gameflix/auth/SubscriptionClient.java:688-699`.
   - **What is wrong:** the correlation-header forwarding is copied inline. `CatalogClient` was just
     refactored into `withForwardedHeaders` for exactly this.
   - **Why it matters:** Debra has two copies to explain.
   - **Fix:** use the same helper shape.

9. **nit (tests)**: missing cases.
   - **Web 503:** `DataExportPagesWebTest` has no test that Auth's 503 on `POST /account/export`
     renders the "try again" error page. I read `ServiceErrorHandler.handleServiceDown` and it would
     produce a sensible 503 page, but no test proves it.
   - **Flow check:** `check_data_export` (`scripts/flow-check.sh:711`) does not check "This link
     works once." or the expiry text on the page (AC-5); only the web test does.
   - **FK fragility:** `AuthApiTests:113` and `ProfileApiTests:114` delete users without first
     clearing `data_export`. They pass only because `DataExportApiTests` cleans up after every
     test; any leftover export row (an aborted run) would break them with an FK error.
   - **Fix:** have them clear `dataExportRepository` too.

10. **nit**: no limit on export requests.
    - **What is wrong:** each `POST /api/v1/users/me/exports` makes two downstream calls and stores
      another full copy of the data.
    - **Why it matters:** a signed-in user can fill the table. This is out of scope for the idea.
    - **Fix:** worth one limitations line, or nothing.

No blockers. The core security properties hold under test and live checks:
- no secrets or other users' rows in the export
- hash-only storage
- single use under concurrency
- the exact public matcher
- no token in logs or audit rows

## Resolution

| # | Outcome |
|---|---|
| 1 | Fixed: `Cache-Control: no-store` on the link page and the file, `nosniff` on the file. Test `exportPages_areNeverCached`. |
| 2 | Fixed: `createExport` is `@Transactional`, so the export row and its audit row are saved together. The service calls sit inside the transaction (TECH_DEBT TD-25 records the held connection). |
| 3 | Recorded in KNOWN_LIMITATIONS (run 24's anonymization removes an account's exports). |
| 4 | Recorded in KNOWN_LIMITATIONS. |
| 5 | Fixed: "Planned for run 24". |
| 6 | Fixed: `print()` removed from `DataExportApiTests`. |
| 7 | Fixed: "Download my data" moved into the Privacy section, as SPEC-R2 8.2 says. |
| 8 | Kept: each client is self-contained and readable on its own; noted. |
| 9 | Fixed: `requestExport_serviceDown_showsTheDownPage`; the flow check looks for "This link works once."; `AuthApiTests` and `ProfileApiTests` clear `data_export` before users (fixture-only change). |
| 10 | Recorded in KNOWN_LIMITATIONS. |
