# Test report

## Release 2.1 (UX backlog, runs 30 to 37)

**Date:** 2026-12-08 · **Commit tested:** `20e6a47` (`main` after run 37, the cover import `82d852d` and the brand colour change D-128)
**Machine:** Debra's Mac (JDK 26 running Java 21 bytecode, Docker Desktop), run by Claude Code with `scripts/verify.sh quick`.
**Result:** 1,106 automated tests, **1,106 passed**, 0 failed, 0 skipped (943 at release 2). End to end: `scripts/flow-check.sh` passed 165 of 165 checks in run 37's full `scripts/verify.sh` at commit `1014d8f`; it was not run again at `20e6a47`, because the demo database had just been reset for the recording and the flow check adds test accounts. The commits after `1014d8f` change only cover images, the stylesheet's colours and documents.

| Module | Test classes | Tests | Passed | Needs |
|---|---|---|---|---|
| auth-service | 28 | 223 | 223 | MySQL from Compose (`auth_test`) for the integration tests |
| catalog-service | 26 | 239 | 239 | nothing (no database) |
| subscription-service | 27 | 271 | 271 | nothing (no database) |
| web-frontend | 53 | 373 | 373 | nothing (no database) |

Commands: `scripts/verify.sh quick` (all four), or per module `scripts/with-env.sh auth ./mvnw verify` (with `docker compose up -d mysql`) and `cd <module> && ./mvnw verify`.

### Tests per class (release 2.1)

| Module | Class | Tests |
|---|---|---|
| auth-service | `AccountDeletionApiTests` | 3 |
| auth-service | `AccountDeletionServiceTest` | 27 |
| auth-service | `AccountSettingsServiceTest` | 4 |
| auth-service | `AdminAccountControllerSecurityTest` | 9 |
| auth-service | `AdminAccountServiceTest` | 15 |
| auth-service | `ApiContractHelperTest` | 10 |
| auth-service | `ApiContractTest` | 1 |
| auth-service | `AuditControllerSecurityTest` | 7 |
| auth-service | `AuditLogRepositoryTest` | 3 |
| auth-service | `AuditServiceTest` | 8 |
| auth-service | `AuthApiTests` | 26 |
| auth-service | `AuthServiceTest` | 8 |
| auth-service | `CatalogClientDeletionTest` | 3 |
| auth-service | `CatalogClientExportTest` | 2 |
| auth-service | `CatalogClientTest` | 2 |
| auth-service | `CorrelationIdFilterTest` | 7 |
| auth-service | `DataExportApiTests` | 4 |
| auth-service | `DataExportServiceTest` | 13 |
| auth-service | `DeletedAccountLoginTest` | 5 |
| auth-service | `LockoutTest` | 14 |
| auth-service | `ProfileApiTests` | 10 |
| auth-service | `ProfileServiceTest` | 14 |
| auth-service | `RefreshEdgeCasesTest` | 3 |
| auth-service | `RefreshTokenServiceRevokeAllTest` | 1 |
| auth-service | `RefreshTokenServiceTest` | 13 |
| auth-service | `SubscriptionClientDeletionTest` | 5 |
| auth-service | `SubscriptionClientTest` | 3 |
| auth-service | `TokenServiceTest` | 3 |
| catalog-service | `AdminGameControllerSecurityTest` | 13 |
| catalog-service | `AdminGameServiceTest` | 28 |
| catalog-service | `AdminPathSecurityTest` | 1 |
| catalog-service | `ApiContractHelperTest` | 10 |
| catalog-service | `ApiContractTest` | 1 |
| catalog-service | `AuditControllerSecurityTest` | 5 |
| catalog-service | `AuditLogRepositoryTest` | 3 |
| catalog-service | `AuditServiceTest` | 8 |
| catalog-service | `CatalogExportControllerSecurityTest` | 3 |
| catalog-service | `CatalogExportServiceTest` | 3 |
| catalog-service | `CorrelationIdFilterTest` | 7 |
| catalog-service | `CurrentUserTest` | 2 |
| catalog-service | `DataSeederTest` | 10 |
| catalog-service | `FavoriteControllerSecurityTest` | 10 |
| catalog-service | `FavoriteServiceTest` | 12 |
| catalog-service | `GameDetailJsonTest` | 2 |
| catalog-service | `GameRowsSecurityTest` | 1 |
| catalog-service | `GameServiceTest` | 62 |
| catalog-service | `InternalPathSecurityTest` | 4 |
| catalog-service | `InternalUserDataControllerSecurityTest` | 5 |
| catalog-service | `KeyIdJwtDecoderTest` | 11 |
| catalog-service | `PlayHistoryControllerSecurityTest` | 14 |
| catalog-service | `PlayHistoryServiceTest` | 13 |
| catalog-service | `PopularGamesJsonTest` | 3 |
| catalog-service | `SeedFileTest` | 5 |
| catalog-service | `UserDataServiceTest` | 3 |
| subscription-service | `AccessCheckControllerTest` | 5 |
| subscription-service | `AccessExplainTest` | 26 |
| subscription-service | `AdminPathSecurityTest` | 1 |
| subscription-service | `AdminSubscriptionControllerSecurityTest` | 8 |
| subscription-service | `AdminSubscriptionServiceTest` | 9 |
| subscription-service | `ApiContractHelperTest` | 10 |
| subscription-service | `ApiContractTest` | 1 |
| subscription-service | `AuditControllerSecurityTest` | 5 |
| subscription-service | `AuditLogRepositoryTest` | 3 |
| subscription-service | `AuditServiceTest` | 8 |
| subscription-service | `CatalogClientCacheTest` | 8 |
| subscription-service | `CorrelationIdFilterTest` | 7 |
| subscription-service | `CurrentUserTest` | 2 |
| subscription-service | `EntitlementServiceTest` | 50 |
| subscription-service | `InternalPathSecurityTest` | 4 |
| subscription-service | `InternalSubscriptionCheckControllerSecurityTest` | 3 |
| subscription-service | `InternalUserDataControllerSecurityTest` | 5 |
| subscription-service | `KeyIdJwtDecoderTest` | 11 |
| subscription-service | `LifecycleJobTest` | 4 |
| subscription-service | `SessionHeartbeatControllerTest` | 8 |
| subscription-service | `SubscriptionExportControllerSecurityTest` | 3 |
| subscription-service | `SubscriptionExportServiceTest` | 4 |
| subscription-service | `SubscriptionPlanChangeControllerTest` | 13 |
| subscription-service | `SubscriptionRenewalControllerTest` | 8 |
| subscription-service | `SubscriptionServiceTest` | 57 |
| subscription-service | `SubscriptionStatesControllerTest` | 5 |
| subscription-service | `UserDataServiceTest` | 3 |
| web-frontend | `AccountCancelPagesTest` | 6 |
| web-frontend | `AccountCancelWebTest` | 9 |
| web-frontend | `AccountDeletionPagesWebTest` | 9 |
| web-frontend | `AccountPageControllerTest` | 2 |
| web-frontend | `AccountPaymentPagesTest` | 10 |
| web-frontend | `AccountPaymentWebTest` | 4 |
| web-frontend | `AccountSettingsPagesTest` | 7 |
| web-frontend | `AdminAccountPagesWebTest` | 21 |
| web-frontend | `AdminAuditGroupingWebTest` | 3 |
| web-frontend | `AdminAuditPagesWebTest` | 16 |
| web-frontend | `AdminDesignWebTest` | 4 |
| web-frontend | `AdminPagesWebTest` | 19 |
| web-frontend | `AuditLogMergerGroupTest` | 4 |
| web-frontend | `AuditLogMergerTest` | 8 |
| web-frontend | `CatalogHomeWebTest` | 17 |
| web-frontend | `CatalogPageControllerTest` | 5 |
| web-frontend | `CatalogTemplateFilesTest` | 2 |
| web-frontend | `ClientCorrelationWiringTest` | 1 |
| web-frontend | `CorrelationHeadersInterceptorTest` | 2 |
| web-frontend | `CoverCardWebTest` | 2 |
| web-frontend | `CoverControllerTest` | 8 |
| web-frontend | `CoverImagesWebTest` | 4 |
| web-frontend | `CoverResolverTest` | 11 |
| web-frontend | `DataExportPagesWebTest` | 6 |
| web-frontend | `FavoriteButtonsWebTest` | 7 |
| web-frontend | `FavoritePagesTest` | 12 |
| web-frontend | `FavoritePagesWebTest` | 5 |
| web-frontend | `GamePageTierChangeWebTest` | 2 |
| web-frontend | `GamePageWebTest` | 11 |
| web-frontend | `GraceBannerWebTest` | 5 |
| web-frontend | `HeartbeatScriptTest` | 3 |
| web-frontend | `HistoryPagesTest` | 3 |
| web-frontend | `HistoryPagesWebTest` | 6 |
| web-frontend | `LoginPageWebTest` | 2 |
| web-frontend | `NoOutsideRequestsTest` | 12 |
| web-frontend | `PlanChangePagesTest` | 10 |
| web-frontend | `PlansPageWebTest` | 4 |
| web-frontend | `PlayHeartbeatTest` | 16 |
| web-frontend | `PlayPageDesignTest` | 2 |
| web-frontend | `PopularOnHomeWebTest` | 3 |
| web-frontend | `ProfileCheckTest` | 11 |
| web-frontend | `ProfilePagesTest` | 20 |
| web-frontend | `ProfilePagesWebTest` | 8 |
| web-frontend | `RateLimitWebTest` | 6 |
| web-frontend | `RateLimiterTest` | 9 |
| web-frontend | `RefreshFlowWebTest` | 1 |
| web-frontend | `RefreshInterceptorTest` | 4 |
| web-frontend | `ServiceErrorHandlerTest` | 3 |
| web-frontend | `SessionsPagesWebTest` | 3 |
| web-frontend | `SubscriberPagesDesignTest` | 10 |
| web-frontend | `SubscriberTemplateFilesTest` | 2 |
| web-frontend | `TemplateConsistencyTest` | 4 |
| web-frontend | `TopBarWebTest` | 9 |

## Release 2 (final, run 28; kept as history)

**Date:** 2026-12-07 · **Commit tested:** `5bdcf8c` (run 29; all 943 tests in one full `scripts/verify.sh`)
**Machine:** Debra's Mac (JDK 26 running Java 21 bytecode, Docker Desktop), run by Claude Code with `scripts/verify.sh`.
**Result:** 943 automated tests, **943 passed**, 0 failed, 0 skipped (938 at run 28, plus 5 search tests in run 29); `scripts/flow-check.sh` 146 of 146 end-to-end checks (the last full `scripts/verify.sh` of each run; run 28's own is in its `result.md`).

| Module | Test classes | Tests | Passed | Needs |
|---|---|---|---|---|
| auth-service | 28 | 223 | 223 | MySQL from Compose (`auth_test`) for the integration tests |
| catalog-service | 24 | 212 | 212 | nothing (no database) |
| subscription-service | 25 | 240 | 240 | nothing (no database) |
| web-frontend | 37 | 268 | 268 | nothing (no database) |

Commands: `scripts/verify.sh quick` (all four), or per module `scripts/with-env.sh auth ./mvnw verify` (with `docker compose up -d mysql`) and `cd <module> && ./mvnw verify`.

### Tests per class

| Module | Class | Tests |
|---|---|---|
| auth-service | `AccountDeletionApiTests` | 3 |
| auth-service | `AccountDeletionServiceTest` | 27 |
| auth-service | `AccountSettingsServiceTest` | 4 |
| auth-service | `AdminAccountControllerSecurityTest` | 9 |
| auth-service | `AdminAccountServiceTest` | 15 |
| auth-service | `ApiContractHelperTest` | 10 |
| auth-service | `ApiContractTest` | 1 |
| auth-service | `AuditControllerSecurityTest` | 7 |
| auth-service | `AuditLogRepositoryTest` | 3 |
| auth-service | `AuditServiceTest` | 8 |
| auth-service | `AuthApiTests` | 26 |
| auth-service | `AuthServiceTest` | 8 |
| auth-service | `CatalogClientDeletionTest` | 3 |
| auth-service | `CatalogClientExportTest` | 2 |
| auth-service | `CatalogClientTest` | 2 |
| auth-service | `CorrelationIdFilterTest` | 7 |
| auth-service | `DataExportApiTests` | 4 |
| auth-service | `DataExportServiceTest` | 13 |
| auth-service | `DeletedAccountLoginTest` | 5 |
| auth-service | `LockoutTest` | 14 |
| auth-service | `ProfileApiTests` | 10 |
| auth-service | `ProfileServiceTest` | 14 |
| auth-service | `RefreshEdgeCasesTest` | 3 |
| auth-service | `RefreshTokenServiceRevokeAllTest` | 1 |
| auth-service | `RefreshTokenServiceTest` | 13 |
| auth-service | `SubscriptionClientDeletionTest` | 5 |
| auth-service | `SubscriptionClientTest` | 3 |
| auth-service | `TokenServiceTest` | 3 |
| catalog-service | `AdminGameControllerSecurityTest` | 13 |
| catalog-service | `AdminGameServiceTest` | 28 |
| catalog-service | `AdminPathSecurityTest` | 1 |
| catalog-service | `ApiContractHelperTest` | 10 |
| catalog-service | `ApiContractTest` | 1 |
| catalog-service | `AuditControllerSecurityTest` | 5 |
| catalog-service | `AuditLogRepositoryTest` | 3 |
| catalog-service | `AuditServiceTest` | 8 |
| catalog-service | `CatalogExportControllerSecurityTest` | 3 |
| catalog-service | `CatalogExportServiceTest` | 3 |
| catalog-service | `CorrelationIdFilterTest` | 7 |
| catalog-service | `CurrentUserTest` | 2 |
| catalog-service | `DataSeederTest` | 1 |
| catalog-service | `FavoriteControllerSecurityTest` | 10 |
| catalog-service | `FavoriteServiceTest` | 12 |
| catalog-service | `GameDetailJsonTest` | 2 |
| catalog-service | `GameServiceTest` | 50 |
| catalog-service | `InternalPathSecurityTest` | 4 |
| catalog-service | `InternalUserDataControllerSecurityTest` | 5 |
| catalog-service | `KeyIdJwtDecoderTest` | 11 |
| catalog-service | `PlayHistoryControllerSecurityTest` | 14 |
| catalog-service | `PlayHistoryServiceTest` | 13 |
| catalog-service | `PopularGamesJsonTest` | 3 |
| catalog-service | `UserDataServiceTest` | 3 |
| subscription-service | `AdminPathSecurityTest` | 1 |
| subscription-service | `AdminSubscriptionControllerSecurityTest` | 8 |
| subscription-service | `AdminSubscriptionServiceTest` | 9 |
| subscription-service | `ApiContractHelperTest` | 10 |
| subscription-service | `ApiContractTest` | 1 |
| subscription-service | `AuditControllerSecurityTest` | 5 |
| subscription-service | `AuditLogRepositoryTest` | 3 |
| subscription-service | `AuditServiceTest` | 8 |
| subscription-service | `CatalogClientCacheTest` | 8 |
| subscription-service | `CorrelationIdFilterTest` | 7 |
| subscription-service | `CurrentUserTest` | 2 |
| subscription-service | `EntitlementServiceTest` | 50 |
| subscription-service | `InternalPathSecurityTest` | 4 |
| subscription-service | `InternalSubscriptionCheckControllerSecurityTest` | 3 |
| subscription-service | `InternalUserDataControllerSecurityTest` | 5 |
| subscription-service | `KeyIdJwtDecoderTest` | 11 |
| subscription-service | `LifecycleJobTest` | 4 |
| subscription-service | `SessionHeartbeatControllerTest` | 8 |
| subscription-service | `SubscriptionExportControllerSecurityTest` | 3 |
| subscription-service | `SubscriptionExportServiceTest` | 4 |
| subscription-service | `SubscriptionPlanChangeControllerTest` | 13 |
| subscription-service | `SubscriptionRenewalControllerTest` | 8 |
| subscription-service | `SubscriptionServiceTest` | 57 |
| subscription-service | `SubscriptionStatesControllerTest` | 5 |
| subscription-service | `UserDataServiceTest` | 3 |
| web-frontend | `AccountCancelPagesTest` | 6 |
| web-frontend | `AccountCancelWebTest` | 9 |
| web-frontend | `AccountDeletionPagesWebTest` | 9 |
| web-frontend | `AccountPageControllerTest` | 2 |
| web-frontend | `AccountPaymentPagesTest` | 10 |
| web-frontend | `AccountPaymentWebTest` | 4 |
| web-frontend | `AccountSettingsPagesTest` | 7 |
| web-frontend | `AdminAccountPagesWebTest` | 21 |
| web-frontend | `AdminAuditPagesWebTest` | 16 |
| web-frontend | `AdminPagesWebTest` | 19 |
| web-frontend | `AuditLogMergerTest` | 8 |
| web-frontend | `CatalogPageControllerTest` | 5 |
| web-frontend | `ClientCorrelationWiringTest` | 1 |
| web-frontend | `CorrelationHeadersInterceptorTest` | 2 |
| web-frontend | `DataExportPagesWebTest` | 6 |
| web-frontend | `FavoriteButtonsWebTest` | 7 |
| web-frontend | `FavoritePagesTest` | 12 |
| web-frontend | `FavoritePagesWebTest` | 5 |
| web-frontend | `GamePageTierChangeWebTest` | 2 |
| web-frontend | `GraceBannerWebTest` | 5 |
| web-frontend | `HeartbeatScriptTest` | 3 |
| web-frontend | `HistoryPagesTest` | 3 |
| web-frontend | `HistoryPagesWebTest` | 6 |
| web-frontend | `LoginPageWebTest` | 2 |
| web-frontend | `PlanChangePagesTest` | 10 |
| web-frontend | `PlansPageWebTest` | 4 |
| web-frontend | `PlayHeartbeatTest` | 16 |
| web-frontend | `PopularOnHomeWebTest` | 3 |
| web-frontend | `ProfileCheckTest` | 11 |
| web-frontend | `ProfilePagesTest` | 20 |
| web-frontend | `ProfilePagesWebTest` | 8 |
| web-frontend | `RateLimiterTest` | 9 |
| web-frontend | `RateLimitWebTest` | 6 |
| web-frontend | `RefreshFlowWebTest` | 1 |
| web-frontend | `RefreshInterceptorTest` | 4 |
| web-frontend | `ServiceErrorHandlerTest` | 3 |
| web-frontend | `SessionsPagesWebTest` | 3 |

What each test proves is in its own three-line comment (Rule / Sends / Expects), and per component in `docs/VERIFICATION.md`.

## Release 1 (2026-12-02, tag `v1.0-demo`)

**Date:** 2026-12-02 · **Commit tested:** the code after prompt P-02 (D-63, D-64); first written for the phase 5 code
**Machine:** Debra's Mac (JDK 26 running Java 21 bytecode, Docker Desktop 29.9.2), run by Claude Code.
**Result:** 54 automated tests, **54 passed**, 0 failed, 0 skipped (51 at the end of phase 6; three added for D-63 and D-64).

Command per module: `./mvnw -B clean verify` (auth-service through `scripts/with-env.sh auth`,
with the Compose MySQL running; the other three with no database and no environment variables).
Raw output: `<module>/target/surefire-reports/` after a run; summaries in `docs/evidence/phase-*.txt`.

### Summary

| Module | Test class | Kind | Tests | Passed |
|---|---|---|---|---|
| auth-service | `AuthApiTests` | Integration: whole app + real MySQL (`auth_test`), MockMvc | 16 | 16 |
| auth-service | `AuthServiceTest` | Unit: JUnit 5 + Mockito, no database | 7 | 7 |
| catalog-service | `GameServiceTest` | Unit: JUnit 5 + Mockito, fixed `Clock` | 10 | 10 |
| catalog-service | `AdminPathSecurityTest` | Web slice: controller + security, no database | 1 | 1 |
| subscription-service | `EntitlementServiceTest` | Unit: JUnit 5 + Mockito, fixed `Clock` | 8 | 8 |
| subscription-service | `SubscriptionServiceTest` | Unit: JUnit 5 + Mockito, fixed `Clock` | 4 | 4 |
| subscription-service | `AdminPathSecurityTest` | Web slice: controller + security, no database | 1 | 1 |
| web-frontend | `CatalogPageControllerTest` | Unit: JUnit 5 + Mockito | 4 | 4 |
| web-frontend | `ServiceErrorHandlerTest` | Unit: plain JUnit 5 | 3 | 3 |
| **Total** | | | **54** | **54** |

Mockito tests (assignment A-05, M-09): 33 — 7 in auth, 10 in catalog, 12 in subscription, 4 in the
frontend. Edge cases are marked `EDGE CASE` in each test's comment.

### What each test proves

### auth-service — `AuthServiceTest` (Mockito)
| Test | Rule |
|---|---|
| `register_normalizesEmail_andStoresHashInsteadOfPassword` | Email trimmed and lower-cased; only the hash is stored; default region US |
| `login_correctPassword_returnsTokenFromTokenService` | Right password → the token from TokenService |
| `login_wrongPassword_throwsGenericError_andCreatesNoToken` (edge) | Wrong password → generic error, no token |
| `login_unknownEmail_throwsSameError_andStillRunsOneHashCheck` (edge) | Unknown email → same error, still one bcrypt check (timing) |
| `findUserById_unknownId_returnsEmpty` (edge) | Unknown id → empty, no exception |
| `legacyRegister_storesNoEmail_regionUS_roleUSER_andHash` | Legacy account: no email, US, USER, hashed |
| `legacyLogin_unknownUsername_throws_andRunsOneHashCheck` (edge) | Legacy login, unknown user → one dummy-hash check |

### auth-service — `AuthApiTests` (integration)
Register 201 without password and with region EU; duplicate email 409; invalid input 400 (short
password, malformed JSON, region `XX`); login 200 with signed token, `exp` = `iat` + 900 and
`region` claim; wrong password 401; unknown email gives the identical 401 body; `/me` with valid
token 200 (with region); `/me` without token, tampered token, expired token → 401; stored password
is a bcrypt-12 hash; CORS allows only http://localhost:8081; and the four legacy cases with
byte-for-byte bodies (`/register` 200, duplicate in another letter case 409, `/login` 200,
`/login` wrong password or unknown user 401).

### catalog-service — `GameServiceTest` (Mockito)
| Test | Rule (docs/SPEC.md section 6) |
|---|---|
| `visibleGame_isReturned` | PUBLISHED and inside the license window → shown |
| `draftGame_isHidden` | DRAFT → hidden from search |
| `gameBeforeLicenseStart_isHidden` | Not started → detail answers "not found" |
| `gamePastLicenseEnd_isHidden` | Ended (end moment excluded) → hidden |
| `leavingSoon_trueAt13Days` / `leavingSoon_falseAt15Days` | 14-day "Leaving soon" window |
| `unknownId_throwsNotFound` (edge) | Unknown id → `GameNotFoundException` (404) |
| `draftGame_hasNoAccessRules` (edge) | A DRAFT game has no access rules → `GameNotFoundException` (404), so it can never be played (D-63) |
| `publishedGameOutsideLicenseWindow_stillHasAccessRules` | A PUBLISHED game outside its window still returns its rules, so LICENSE_EXPIRED still works (D-63) |
| `tierFilter_returnsGamesAvailableAtThatTier` | `tier=2` returns tier 1 and 2 games and excludes tier 3 (D-64) |

### subscription-service — `EntitlementServiceTest` (Mockito)
| Test | Rule (docs/SPEC.md section 7) |
|---|---|
| `noSubscription_isDenied` | Condition 1 → `NO_SUBSCRIPTION`, nothing saved |
| `tierTooLow_isDenied_namingTheRequiredPlan` | Condition 2 → `TIER_TOO_LOW`, message names Ultimate |
| `licenseExpired_isDenied` | Condition 3 → `LICENSE_EXPIRED` |
| `regionBlocked_isDenied` | Condition 4 → `REGION_BLOCKED` (EU token, US-only game) |
| `sessionLimit_isDenied` | Condition 5 → `SESSION_LIMIT`, singular message |
| `allConditionsPass_sessionIsCreated` | Grant → session saved with title and start time |
| `catalogUnreachable_returns503_andCreatesNothing` (edge) | Catalog down → 503, no lookups, nothing saved |
| `staleSession_doesNotCountTowardLimit` (edge) | A session last seen 181 s ago does not count |

### subscription-service — `SubscriptionServiceTest` (Mockito)
Checkout without the acknowledgement → 400 and nothing saved (edge); PAID → ACTIVE with period end
exactly one calendar month later; DECLINED → row deleted; second checkout while ACTIVE → 409.

### Security slices (both API services)
`AdminPathSecurityTest.adminPath_withUserToken_returns403`: a correctly signed USER token gets 403
on `/api/v1/admin/**` (rule E-7).

### web-frontend
`CatalogPageControllerTest`: the game page offers Register (signed out), Subscribe (no plan),
Play (plan covers the tier) or "Upgrade to Premium" (plan too low — edge).
`ServiceErrorHandlerTest`: a 401 clears the cookie and redirects to `/login?expired`; an
unreachable service renders `error.html` with status 503 (edge); the cookie is HttpOnly,
SameSite=Strict, Path=/, Max-Age=900.

### Checks beyond the automated tests
| Check | Result | Evidence |
|---|---|---|
| Legacy endpoints byte for byte with curl | pass | `docs/evidence/phase-1.txt` |
| Catalog search, filters, validation, 404s, 401 without token | pass | `docs/evidence/phase-2.txt` |
| All five reason codes, a 201 grant, 503 with Catalog stopped (curl) | pass (re-run after P-02) | `docs/evidence/phase-3.txt`, `docs/evidence/prompt-02.txt` |
| DRAFT game: access rules 404, play request 404 and no session; tier filter "available at" | pass | `docs/evidence/prompt-02.txt` |
| Browser flows driven with curl (34 checks), 503 page with Subscription stopped | pass | `docs/evidence/phase-4.txt` |
| Clean clone → five healthy containers, non-root user 10001, same checks in containers | pass | `docs/evidence/phase-5.txt` |
| Trivy `--severity CRITICAL --exit-code 1` on all four images | pass (after Tomcat 11.0.29) | `docs/evidence/trivy-*.txt` |
| GitHub Actions run | **not verified** from this Mac | see `docs/STATUS.md` |
| Real browser, keyboard and screen reader | **for Debra** | see `docs/STATUS.md` |

### Not covered by tests
Repository queries and the full security filter chains of Catalog and Subscription run only in
the curl checks (no integration tests without MySQL, TD-02); `CatalogClient`'s HTTP handling is
mocked in unit tests (its real 404 and 503 behaviour is in the phase 3 evidence); the frontend's
register, checkout and play controllers are covered by the curl flow, not by unit tests.
