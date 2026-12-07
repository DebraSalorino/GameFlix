# Review: 21-admin-accounts

Reviewer: independent code review (Claude Code subagent), 2026-12-07.
Scope: `git diff main...HEAD` on `run/21-admin-accounts` (fa717a9) against `spec.md`, `idea.md`,
`assumptions.md`, SPEC-R2 3.2, 4.7, 7.3, 7.8/7.9, 8.3, 8.4, D-102, rules E-1/E-7,
`docs/architecture.md`, `docs/conventions.md`.

What I ran: `work/active/21-admin-accounts/acceptance.sh` (31 passed, 0 failed, 0 skipped, live stack);
the new test classes (`AdminAccountServiceTest` 14, `AdminAccountControllerSecurityTest` 9,
`AdminSubscriptionServiceTest` 8, `AdminSubscriptionControllerSecurityTest` 8,
`AdminAccountPagesWebTest` 18, `AdminPagesWebTest` 18): all green, and the counts match VERIFICATION.md.
I also ran read-only SQL: `auth.users.username/email` use `utf8mb4_0900_ai_ci`, so search ignores case,
and the flow check's override row (user 66, game 9, `2031-06-15 12:30:00`) is stored in UTC.

I checked these and they hold: refresh (`AuthService.refresh` → `tokenService.createToken(foundUser)`) and
profile selection (`ProfileService` reads the user by id) both read the stored user, so a changed region
does reach the next token. `Containing` derived queries escape `%`/`_`. Both `AuditService.record`
methods accept a null map and null values. The admin cancel joins `SubscriptionService.cancel`'s
transaction (REQUIRED), so a `@Version` conflict rolls back the audit row too and is answered by the
existing `OptimisticLockingFailureException` handler. Comparing `expiresAt` to now uses `!isAfter`, so an
expiry equal to now is a 400, and a test covers it. A missing `userId` on `GET /overrides` is a
`MissingServletRequestParameterException`, which the generic handler answers 400 (not 500). The PUT
answers 405 and does not call the service. `AdminInterceptor` covers `/admin/**`. No template
reuses an id that the shared header also uses. `th:text` escapes the reason. `#temporals.format(x, p, 'UTC')`
resolves to the `(Temporal, String, String zoneId)` overload.

No blockers.

## Findings

1. **should-fix**: `web-frontend/src/main/java/com/gameflix/web/AdminAccountPageController.java:97`.
   `catch (RestClientException unavailable)` catches every failed Subscription call, not only "cannot be reached".
   Every `HttpClientErrorException` (401, 403, 404), every 5xx, and any response-mapping error are all shown as
   "Subscription details are not available right now." The spec says `view` is null "when Subscription cannot be
   reached". Why it matters:
   (a) A 401 from Subscription (for example a token signed with a rotated-out key) no longer goes to
   `ServiceErrorHandler.handleUnauthorized` (clear the cookie, redirect to `/login?expired`).
   (b) A DTO mismatch between `web.dto.AdminSubscriptionView` and the service's record would quietly show
   "not available" for every account. The web tests mock the client, so no test would notice it, and the
   administrator would misread a bug as an outage.
   Fix: catch `ResourceAccessException | HttpServerErrorException` only, the pair `ServiceErrorHandler.handleServiceDown`
   already treats as "down". Let other exceptions reach the advice. Add one web test showing that a 401
   from `adminAccountView` redirects to `/login?expired`.

2. **should-fix**: `scripts/flow-check.sh:653-660` (`check_admin_override`). The step "no plan, no override:
   tier-3 game refused" PASSes whenever the page does not contain "Now playing Starfall Cartographers".
   That also happens when the sign-in failed (its result at 653-654 is never checked, and `POST /play` then
   answers a 302 with an empty body), when `STARFALL_ID` is empty (`check_seed_lookup` failed, so
   `POST /play/` gives 404), and when the play redirects to `/profiles`. The negative half of AC-5 can
   therefore pass without proving anything. Fix: check the sign-in with `expect_status ... "302" ...` as the
   other checks do, and assert the denial itself: the `deniedMessage` alert that `play.html` renders
   (`role="alert"`, the no-plan message).

3. **should-fix**: `subscription-service/.../AdminSubscriptionService.java:105-112` and `AdminAccountPageController.java:167`.
   An override is saved for any `userId`/`gameId`, whether or not it exists. Subscription cannot check them (E-1,
   no service-to-service call for this), and the page controller does not either. Account ids are
   auto-increment, so an override created for an id above the current maximum, through the API or a hand-edited
   `/admin/accounts/{id}/overrides` POST, gives a game to whoever registers with that id later, until the
   expiry (the flow check uses 2031). A wrong game id has the same effect on a game created later. The spec
   does not require a check, so this is not a contract break. But the risk is not written down anywhere:
   `assumptions.md`, `KNOWN_LIMITATIONS.md` and D-102 are all silent. Cheapest fix within E-1: in
   `AdminAccountPageController.createOverride`, call `authClient.adminGetAccount(token, userId)` first (a 404
   ends at the error page) and, if wanted, `catalogClient` for the game. At minimum, add a KNOWN_LIMITATIONS
   row saying the override API does not check that the user or game exists.

4. **nit**: `auth-service/.../SecurityConfig.java:96-97` still says "(the audit log now; account administration
   later)". `subscription-service/.../SecurityConfig.java:58-59` still says "No admin endpoints exist yet;
   future ones drop into an already protected path." Both are now false. Debra reads these comments on camera.

5. **nit**: conventions, "Explain each unfamiliar annotation in one line the first time it appears in a file":
   - `AdminSubscriptionController.java` never explains `@GetMapping`, `@PathVariable`, `@PutMapping`,
     `@PostMapping`, `@Valid`, `@RequestBody` or `@RequestParam`.
   - `AdminAccountController.java` never explains `@GetMapping`, `@PathVariable` (line 55), `@PutMapping` (66),
     `@RequestBody` or `@PostMapping`.
   - `OverrideRequest.java`'s comment covers only `@NotBlank`/`@Size`, not `@NotNull`.

6. **nit**: conventions, "Mark each security decision with `// SECURITY:`". The new code has none, even though it
   makes several security decisions:
   - the administrator's id comes from the token subject, never the body (`AdminAccountController.java:69,79`, and `createdBy` in `AdminSubscriptionService`);
   - the page controller has no role check of its own and relies on `AdminInterceptor` (assumption 9; only in the class Javadoc);
   - the PUT exists only to refuse (`AdminSubscriptionController.java:59`).

7. **nit**: conventions, "a plain-English comment above each step". `AdminSubscriptionService.createOverride`
   (105-119) has no step comments for the check, the save, the audit map or the audit call. `cancel` has one
   comment for two steps. By comparison, `AdminAccountService` follows the convention.

8. **nit**: `AdminAccountService.java:110` (`unlock`). An unlock of an account that is not locked still writes an
   `ACCOUNT_UNLOCKED` row (before `{"lockedUntil": null, "failedLoginCount": 0}`). `changeRegion` deliberately
   writes nothing when nothing changes (assumption 3). The web page hides the button unless LOCKED, but the API
   does not. Either skip the row when there was neither a lock nor a count, or record the choice in
   `assumptions.md`.

9. **nit**: Auth has no `OptimisticLockingFailureException` handler (`GlobalExceptionHandler`). `User` has
   `@Version`, so a region change or unlock that races a sign-in failure (which updates the same row)
   answers 500 instead of 409. This is rare, and the web page then shows the 502 error page. Subscription
   already maps the same exception to 409.

10. **nit**: tests missing for behaviour the code relies on:
    - `AdminSubscriptionService.getAccountView` rethrowing a non-404 `ApiException` (line 67-71). Only the
      404 → null path is tested.
    - The web account page when Auth answers 404 for an unknown id (it should reach
      `ServiceErrorHandler.handleNotFound`).
    - AC-1's "a later token carries it". No run-21 test exercises refresh after a region change. The behaviour
      is correct (see above) but is covered only indirectly by the older `TokenServiceTest`. Name that test in
      the spec trace, or add one `AuthServiceTest` case.

11. **nit**: `web-frontend/.../templates/admin/account.html:74,90,105`. The invoices, sessions and overrides tables
    have no `<caption>`, while `admin/accounts.html`, `admin/games.html` and the user's `account.html` tables
    all have one. They do sit in `aria-labelledby` sections with `scope="col"` headers, so this is about
    consistency, not a WCAG failure.

12. **nit**: `AdminAccountPageController` Javadoc for `accounts`, `account`, `changeRegion`, `unlock`, `cancel` and
    `createOverride` omits `@param request` / `@param model`. Other parameters are documented.

## Records
CHANGELOG, VERIFICATION (test counts verified), KNOWN_LIMITATIONS (lockout and override rows updated; the new
audit-viewer row is accurate: `/api/v1/admin/audit` exists in all three services), the walkthrough and D-102
match the code. The only gap is finding 3: nothing records that overrides are not checked against existing
users or games.

## Resolution

| # | Outcome |
|---|---|
| 1 | Fixed. Only `ResourceAccessException` and `HttpServerErrorException` show the notice; everything else reaches `ServiceErrorHandler`. Test `accountPage_subscriptionSays401_signsOut`. |
| 2 | Fixed. The free user's sign-in is checked (302 home) and the refusal must show "Subscribe to play this game." |
| 3 | Fixed on the page: `createOverride` asks Auth for the account first (404 page for an unknown id; test `createOverride_unknownAccount_createsNothing`). The API's own lack of a user/game check (E-1) is in KNOWN_LIMITATIONS and assumption 11. |
| 4 | Fixed: both SecurityConfig comments. |
| 5 | Fixed: annotation explanations in both admin controllers and `OverrideRequest`. |
| 6 | Fixed: `// SECURITY:` on the token-subject admin id, `createdBy`, the 405 PUT, the account check and the interceptor reliance. |
| 7 | Fixed: step comments in `createOverride` and `cancel`. |
| 8 | Fixed: nothing to clear → no save, no row. Test `unlock_nothingToClear_changesNothing`. |
| 9 | Fixed: Auth maps `OptimisticLockingFailureException` to 409. |
| 10 | Fixed: `getAccountView_otherRefusal_isNotHidden`, `accountPage_unknownAccount_is404`; the token claim is traced in assumption 12. |
| 11 | Fixed: captions on the three tables. |
| 12 | Fixed: `@param request` / `@param model` added. |
