# Verification notes

Each significant generated component, the test that exercises it, and one change Debra might
consider when reviewing it.

| Component | Test that exercises it | One change to consider |
|---|---|---|
| `auth-service/` (copied in phase 0) | `AuthApiTests` (16), `AuthServiceTest` (7) | none |
| `AuthService.register` region default, `TokenService` region claim, `UserResponse.region` | `AuthApiTests.register_success_...`, `register_invalidInput_...`, `login_success_...`, `me_validToken_...`; `AuthServiceTest.register_normalizesEmail_...` | Make region a Java enum so a typo in code cannot store "Us". |
| `LegacyAuthController`, `AuthService.legacyRegister/legacyLogin`, legacy wording in `GlobalExceptionHandler` | `AuthApiTests.legacy...` (4, exact bodies); `AuthServiceTest.legacyRegister_...`, `legacyLogin_unknownUsername_...` | Answer 401 instead of 400 for a malformed legacy login body, if "anything else" should include it (D-30). |
| `auth-service/DataSeeder` (administrator) | None automated; startup log line in `docs/evidence/phase-1.txt` | Add a Mockito test that a second start does not create a second admin. |
| `docker/mysql-init/01-schemas.sh` | Indirectly: the auth tests connect as `gameflix_auth` to `auth_test` | Give each account only `SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES` instead of `ALL`. |
| `GameService` (visible, leaving soon, search, paging, `currentTierRank`) | `GameServiceTest` (7): visible returned, DRAFT hidden, before start hidden, past end hidden, leaving soon at 13 and 15 days, unknown id | Add a test for the filters (q, genre, tier, region) and for a page past the end. |
| Catalog `SecurityConfig` (public paths, access-rules needs a token, admin needs ADMIN) | `AdminPathSecurityTest.adminPath_withUserToken_returns403`; curl in `docs/evidence/phase-2.txt` (401 without token, 401 tampered) | Add a test that `/access-rules` without a token is 401. |
| Catalog `GlobalExceptionHandler` | curl: `tier=7`, `tier=abc`, `size=49&region=XX`, unknown id | Return 404 (not "Request not supported") text that names the path for unknown URLs. |
| Catalog `DataSeeder` | Startup log and `GET /api/v1/games?q=` in `docs/evidence/phase-2.txt` | Read the sample games from a JSON file instead of Java code. |
| `EntitlementService` (five conditions, grant, stale sessions, list and end) | `EntitlementServiceTest` (8): one per reason code, grant, Catalog unreachable, stale session; curl in `docs/evidence/phase-3.txt` | Add tests for `endSession` (owner, other user, missing) and for the plural SESSION_LIMIT message. |
| `CatalogClient` (RestClient, 404 vs 503, header forwarding) | Mocked in `EntitlementServiceTest`; real behaviour in `docs/evidence/phase-3.txt` (404 unknown game, 503 with Catalog stopped) | Add a test with a local mock HTTP server (`MockRestServiceServer`) for timeouts and 5xx. |
| `SubscriptionService` (plans, checkout, confirmPayment, current) | `SubscriptionServiceTest` (4); curl in `docs/evidence/phase-3.txt` | Make `checkout` one transaction (TD-07). |
| Subscription `SecurityConfig` + `CurrentUser` (rule E-1) | `AdminPathSecurityTest` (E-7); every curl call in phase 3 | Refuse tokens that lack a `region` claim at the converter instead of at condition 4. |
| Subscription `GlobalExceptionHandler` | curl: 400 acknowledgement, 400 `WEEKLY`, 403, 404, 409, 503 | Give the 400 for an unreadable enum an `errors` entry naming the field. |
| `CatalogPageController` (grid, filters, paging, detail by viewer) | `CatalogPageControllerTest` (4 viewer states); curl flow in `docs/evidence/phase-4.txt` | Show plan names instead of "Tier N" in the grid (D-50). |
| `TokenCookie` + `ServiceErrorHandler` (rule E-8, A-08) | `ServiceErrorHandlerTest` (3): 401 → cookie cleared + `/login?expired`; unreachable → 503 error page; cookie attributes | Add `Secure` once HTTPS exists (D-49). |
| `AccountPageController`, `SubscriptionPageController` | curl flow in `docs/evidence/phase-4.txt` (34 checks) | Add MockMvc tests for the register 400 field errors and the play denial links. |
| Thymeleaf templates (landmarks, labels, error text next to fields) | curl flow; Debra's browser check | Run an accessibility checker (axe) on each page; that CI gate is deferred. |
| `compose.yaml`, `docker/mysql-init/01-schemas.sh`, Dockerfiles | Clean clone + `scripts/demo-reset.sh` in `docs/evidence/phase-5.txt` (all healthy, non-root 10001, 34 flow checks, five reason codes) | Add `restart: unless-stopped` to the application services. |
| `scripts/build-jars.sh`, `scripts/demo-reset.sh` | Used for the clean-clone check | Ask for confirmation in `demo-reset.sh` before deleting the volume. |
| `.github/workflows/ci.yml` | NOT VERIFIED from this Mac (no `gh`, private repository); inputs checked against each pinned action's `action.yml` | Add a scheduled weekly run so new CVEs in unchanged images are caught. |
| `scripts/make-env.sh`, root `README.md` | README followed step by step in a fresh clone: `docs/evidence/phase-6.txt` (30 s to healthy with warm caches, 34 flow checks) | Print where the admin password is after creating `.env` (without printing the password). |
| `docs/` (ADRs, test report, AI disclosure, known limitations) | Read against `DECISION_LOG.md` and the test reports | Fill in the "—" SRS numbers in `KNOWN_LIMITATIONS.md` (D-62). |
| `GameService.getAccessRules` PUBLISHED-only rule (D-63) | `GameServiceTest.draftGame_hasNoAccessRules`, `publishedGameOutsideLicenseWindow_stillHasAccessRules`; curl in `docs/evidence/prompt-02.txt` (DRAFT game 404, no session) | Return the game's status in the access rules too, so Subscription could log why a play was refused. |
| `GameService.matchesFilters` "available at tier" (D-64) and the catalog page label | `GameServiceTest.tierFilter_returnsGamesAvailableAtThatTier`; curl in `docs/evidence/prompt-02.txt` (tier=1/2/3 → 4/7/10 games, label "Available at tier 2") | Label the options with plan names ("Available with Premium") once the home page may call Subscription (D-50). |
| `scripts/flow-check.sh` (run 01) | Itself: 46 checks against the running stack; `work/done/01-safety-net/acceptance.sh` proves it fails (exit 1) with Catalog stopped | Add an option to run one check at a time while debugging. |
| Flyway `V1__init.sql` × 3, `ddl-auto=validate`, baseline settings (run 02) | `AuthApiTests` (Flyway migrates `auth_test`); `docs/evidence/run-02-flyway.txt` (v1.0-demo volume baseline, fresh volume); `docs/evidence/run-02-flyway-validation.txt` (probe column stops startup) | Add a CI job that starts each service on an empty MySQL. |
| Audit log (`AuditLogEntry`, `AuditLogRepository`, `AuditService`, `AuditController`, `V2__audit_log.sql`) ×3 (run 03) | `AuditServiceTest`, `AuditLogRepositoryTest`, `AuditControllerSecurityTest` per service | A database-level guard against UPDATE/DELETE (TD-11). |
| `CorrelationIdFilter` ×3, `CorrelationHeadersInterceptor` (run 03) | `CorrelationIdFilterTest` per service, `CorrelationHeadersInterceptorTest`; flow check `check_correlation` | Also forward the headers on Subscription → Catalog calls. |
| `TokenService` kid + `issueServiceToken`, Auth `jwtEncoder` with a key id (run 04) | `TokenServiceTest`; `AuthApiTests` | Give Auth a two-key decoder too, so `/api/users/me` survives a rotation. |
| `KeyIdJwtDecoder` ×2, `/api/v1/internal/**` → SERVICE, `CurrentUser.profileId` (run 04) | `KeyIdJwtDecoderTest`, `InternalPathSecurityTest`, `CurrentUserTest` (Catalog and Subscription) | A live rotation rehearsal in the flow check. |
| `SchedulingConfig` ×2 and the jobs properties (run 04) | `acceptance.sh` (static); auth tests run with jobs off | none until a job exists |
