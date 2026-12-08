# Review: 25-api-contract

Independent review of `git diff main...run/25-api-contract` against `spec.md`, `idea.md` and
`docs/conventions.md`. Reviewer had no part in the build.

## What was checked

- **Endpoint sets.** Every `@*Mapping` in the three services' `src/main/java`, compared by hand
  with the `paths` in the three files: auth 23, catalog 24 and subscription 26 operations.
  The legacy `POST /register` and `POST /login` are included. Nothing is missing or extra.
  `ApiContractTest` passes in all three modules (run locally: catalog, subscription, and auth
  through `with-env.sh`).
- **Access.** `x-gameflix-access` on every operation matches each `SecurityConfig`:
  auth public matchers (register/login both forms, refresh/logout, `/api/v1/exports/*`,
  account-recovery), `/api/v1/admin/**` ADMIN, the rest `hasAnyRole(USER, ADMIN)`. Catalog and
  subscription: `/internal/**` SERVICE, `/admin/**` ADMIN, the listed GETs public, the rest
  SIGNED_IN. `security` is `[]` exactly when PUBLIC and `[{"bearerAuth": []}]` otherwise.
- **File shape.** Each file has `openapi` 3.1.0, `info` with title, version 2.0.0 and
  description, `servers`, and `bearerAuth` (http/bearer/JWT). Every operation has an
  `operationId` (none repeated) and a `summary`. Every path variable has a `parameters` entry
  with the right type. No `requestBody` and no response `content`. Every response has a
  `description`.
- **Statuses, spot-checked against the controllers, services and handlers (more than 10):**
  - Auth: legacy `/login` 200/400/401. 400 is only for an unreadable body; a missing field
    gives 401, as `LegacyAuthController` says.
  - Auth: refresh 200/401 (the unreadable-body handler sends 401 for refresh); logout 204.
  - Auth: `POST /users/me/deletion` 404/409/400/503 (`AccountDeletionService`);
    `POST /users/me/exports` 404/503; `GET /exports/{t}` 410.
  - Auth: `GET /api/users/me` 401 when the account is gone; profiles 403 for another account
    and 409 (`ProfileService`).
  - Catalog: `DELETE /admin/games/{id}` 405; `POST /admin/games/{id}/delist` 409 (license not
    started); tier-schedule 404/409; favorites and play-history 409 "Choose a profile first".
  - Catalog: `GET /games` query rules match `GameSearchParams` (q ≤ 100, genre ≤ 50, tier 1 to 3,
    region US/EU/UK, size 1 to 48); admin games size 1 to 50, default 20.
  - Subscription: checkout 400/404/409; payment-confirmation 403/404/409; `/current` 404;
    cancel 409; admin `PUT .../subscription` 405; overrides 400; internal endpoints 403 when
    the path user and the token user differ.

  All of these are plausible. The 401 on public paths is listed only for `GET /api/v1/plans`.
  That is a deliberate choice, recorded in assumptions.md 3, and the frontend sends no token to
  Catalog's public paths.
- **Helper.**
  - The three `ApiContract` copies are identical apart from the package and one Javadoc
    example. The three `ApiContractHelperTest` copies differ only in the package.
  - `key` normalises `{anything}` to `{}` and upper-cases the method.
  - `ignored` covers `/error`, `/actuator` and `/actuator/...`. It runs before the method-less
    check, so `BasicErrorController`'s method-less `/error` mapping cannot trip it.
  - `readContract` checks 3.1.0 and names the file. It only counts the eight HTTP-method keys.
- **Tests.** All three ApiContractTest copies have the same structure, and so do the three
  ApiContractHelperTest copies.
  - `ApiContractHelperTest` proves AC-3 and AC-4 with the exact messages from the spec, using
    `assertEquals` on the full list. There are 8 tests per service, as the records say.
  - `ApiContractTest` follows AC-2: `@WebMvcTest` + `@Import(SecurityConfig.class)`, every
    dependency a `@MockitoBean`, the `../docs/api/` path and the qualified
    `requestMappingHandlerMapping`.
  - Code style: Javadoc on the classes and methods, three-line test comments, annotations
    explained once per file, no `var`.
- **Records.**
  - TD-26 is accurate: it names what is not checked (bodies, access, statuses) and the
    copy in three modules.
  - VERIFICATION is accurate (8 + 1 tests per service). The walkthrough matches the code.
  - CI and `scripts/verify.sh` both run `./mvnw verify` with the full checkout, so `../docs`
    exists.
  - D-108 matches the code. The operation counts in the evidence (23 / 24 / 26) are correct.

## Findings

No blockers. No should-fix items. Five nits, all optional.

1. **nit: the method-less mapping rule is untested.** `*/src/test/java/.../ApiContract.java:127-131`
   (all three copies). The spec's helper table and assumptions.md 4 promise that a mapping with
   no HTTP method throws `IllegalStateException`, but no test exercises that branch.
   Fix: add one test to `ApiContractHelperTest`:
   - Build `RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();`.
   - Call `mapping.registerMapping(RequestMappingInfo.paths("/api/v1/any").build(), new Object(), Object.class.getMethod("toString"));`.
   - Then `assertThrows(IllegalStateException.class, () -> ApiContract.readCode(mapping))`.

   A second test could register `/error` without a method and assert an empty set. That proves
   `ignored` is applied before the throw.

2. **nit: two contract paths that differ only in variable name merge silently.**
   `ApiContract.java:100-104`. Suppose a file lists `GET /api/v1/games/{id}` and also
   `GET /api/v1/games/{gameId}`. Both become `GET /api/v1/games/{}`, so the duplicate (a likely
   copy-paste error) passes.
   Fix: `if (!keys.add(key(name, path))) { throw new IllegalStateException(file + " lists " + key(name, path) + " twice"); }`.
   Add a matching fixture test if wanted.

3. **nit: the evidence output is filtered without saying so.**
   `docs/evidence/run-25-api-contract.txt:6-9`. The assertion message really begins with
   "The API contract and the code differ:". The file shows only the second line, printed twice
   (once from the test report, once from the surefire summary), and looks like raw output.
   Fix: add "(output filtered to the result lines)" after the command on line 5.

4. **nit: a method name in auth's test says less than the method does.**
   `auth-service/src/test/java/com/gameflix/auth/ApiContractTest.java:49`. The
   `@DynamicPropertySource` method `jwtSecret` also sets `gameflix.cors.allowed-origin`.
   Fix: rename it `testProperties`. The Javadoc already describes both settings.

5. **nit: the CHANGELOG line names paths only.** `CHANGELOG.md:8` says "list different
   paths", but the check compares paths *and methods*.
   Fix: "... list different paths or methods (run 25)."

## Fixes (Claude Code, after the review)
1. Fixed: `ApiContractHelperTest.readCode_mappingWithoutMethod_throws` in all three services.
2. Fixed: `readContract` refuses a key listed twice; `readContract_samePathTwice_throws` proves it.
3. Fixed: the evidence file says its output is filtered.
4. Fixed: Auth's `ApiContractTest.jwtSecret` renamed `testProperties`.
5. Fixed: CHANGELOG says "paths or methods".
