# Review: 03-audit-and-correlation

Reviewer: independent code review (no part in the build), 2026-12-07.
Scope: `git diff main...HEAD` on `run/03-audit-and-correlation`, checked against `spec.md`
(contract, AC-1 to AC-9), `idea.md`, `assumptions.md`, SPEC-R2 section 3.2, `docs/conventions.md`
and `docs/architecture.md`.

What I ran:
- `acceptance.sh`: 18 passed, 0 failed, 0 skipped.
- Module tests: catalog, subscription and web-frontend `./mvnw -q test` all exit 0; auth
  (`scripts/with-env.sh auth ./mvnw test`) 40 tests, 0 failures, including `AuthApiTests` (16),
  so `/api/users/me` and the legacy endpoints still work with the new role converter.
- Read-only curl against the running stack: all three services echo `X-Correlation-Id` on 200 and
  on 401 responses (with no token, and with a bad token). So the filter does run before Spring
  Security.
- The audit classes are byte-identical across the three services once the package name is
  normalised, and so are the four test classes apart from paths. Findings 1 to 6 therefore apply
  to all three services.

## Findings

### 1. blocker: an `X-Forwarded-For` made only of commas crashes every request
`*/CorrelationIdFilter.java:71` (auth, catalog, subscription):
`forwardedFor.split(",")[0]`. `String.split` drops trailing empty strings, so `",".split(",")`
(and `",,,"`) returns an **empty array**, and `[0]` throws `ArrayIndexOutOfBoundsException`.
Reproduced on the running stack:
- `curl -H 'X-Forwarded-For: ,' http://localhost:8082/api/v1/genres` returns 401. Without the
  header it returns 200.
- `/actuator/health` on 8080, 8082 and 8083 returns 401 with that header.
- The catalog log shows `ERROR ... java.lang.ArrayIndexOutOfBoundsException: Index 0 out of bounds
  for length 0` with a full stack trace for each request.

You see 401, not 500, because the exception is forwarded to `/error`, which Spring Security then
refuses. Any caller, without a token, can make any request on any endpoint fail and write an
ERROR stack trace to the logs. The filter exists to sanitise exactly this header, and no test
covers it. A fix that keeps the code straight-line: `String[] entries = forwardedFor.split(",");`
and an `if (entries.length > 0)` guard, or use `forwardedFor.split(",", -1)`. Add a
`CorrelationIdFilterTest` case for `","` that expects the fallback to `getRemoteAddr()`.

### 2. should-fix: nothing proves the frontend clients send the headers (AC-6 is half-proven)
`web-frontend/src/test/java/com/gameflix/web/CorrelationHeadersInterceptorTest.java:50-89`
calls `interceptor.intercept(...)` directly. The behaviour that idea.md "Done when 5" asks for
("outgoing calls carry both headers") depends on the `.requestInterceptor(correlationHeaders)`
lines in `AuthClient`, `CatalogClient` and `SubscriptionClient`. No test exercises those lines.
Deleting any of them would keep every unit test and the new flow check green: `check_correlation`
calls the services directly, not through the frontend. So a regression in the real wiring would
go unnoticed. Add one test per client, or one representative client test, that builds the client
and asserts both headers on the request (`MockRestServiceServer` or an equivalent stub).

### 3. should-fix: `listPage` and the real repository have no test
`*/AuditService.java:91-101`, `*/AuditLogRepository.java:35`. `AuditControllerSecurityTest`
mocks `AuditService`, and `AuditServiceTest` only covers `record`. The following are therefore
untested:
- the "newest first" ordering (SPEC-R2 3.2);
- the entity-to-DTO mapping, which is 12 positional constructor arguments of which 8 are
  `String`, so a swapped pair would compile;
- the defaults page 0 and size 50 in `AuditController.listAudit`;
- the 400 for `size=0`, `size=51` and `page=-1`.

Nothing ever inserts a row either: nothing calls `record` yet, and `ddl-auto=validate` does not
exercise the insert. The first real insert will happen in run 05. At minimum, add a
`listPage` unit test (mocked repository returning two entries, check field mapping and
page/size/total) and a controller test for the 400 bounds. An Auth integration test against
`auth_test` that runs `record` then `listPage` would also prove the insert.

### 4. should-fix: the sensitive-key guard does not look inside nested maps
`*/AuditService.java:107-119` checks only the top-level keys of `before` and `after`.
`record(..., Map.of("user", Map.of("passwordHash", "...")))` passes the check, and
`toJson` writes the hash into `after_json`. SPEC-R2 3.2 says before/after "Never a password,
hash or token", and the walkthrough and Javadoc present the guard as enforcing that. The contract
only says "a key of before or after", so this is within the letter of the spec. Later runs that
pass a sub-object (for example a profile, runs 20, 21, 23) would still slip past the guard. Either
check nested `Map` values the same way (a short recursive check), or document the top-level-only
limit in the Javadoc and in `TECH_DEBT.md` so callers know it.

### 5. nit: `rejectSensitiveKeys` throws a `NullPointerException` on a null key
`*/AuditService.java:112`: `key.toLowerCase(...)` with a `HashMap` that holds a null key gives an
NPE, not the documented `IllegalArgumentException`. The same happens for a null `actor` at
line 79. These are unlikely, and the outcome (nothing saved) is the same. Noted only for
accuracy.

### 6. nit: a `source_ip` from the connection address can be longer than 45 characters
`*/CorrelationIdFilter.java:67` and `AuditLogEntry.java:64`. Forwarded values are limited to 45
characters by the IPv6 pattern. The `getRemoteAddr()` fallback is not checked. An IPv6 link-local
address with a zone id (for example `fe80:0:0:0:...:%enp0s31f6`) can exceed `varchar(45)`, and in
MySQL strict mode the insert, and with it `record`, would then fail. This is unlikely in Compose.
Truncate the value or leave it out.

### 7. nit: house style gaps in the new classes
These go against `docs/conventions.md` ("Javadoc ... where it sits ... which SPEC item"; "a
comment above each step"):
- The private helpers have Javadoc with only `@param`/`@return`, and no sentence on what they do,
  where they sit or which SPEC item they serve: `CorrelationIdFilter.looksLikeIpAddress`,
  `AuditService.rejectSensitiveKeys`, `AuditService.toJson`, and
  `CorrelationHeadersInterceptor.currentBrowserRequest`. The same holds for every getter of
  `AuditLogEntry`.
- These steps have no comment above them: `CorrelationIdFilter` lines 79-83 (store attributes,
  echo header, continue the chain); `AuditService.record` lines 79-81 (build and save);
  `AuditService.listPage` lines 92-100; `AuditController.listAudit` lines 40-48 (defaults).

### 8. nit: the Subscription → Catalog call does not forward the headers, and only VERIFICATION records it
`subscription-service/.../CatalogClient.java` is not changed (assumptions.md item 6). As a result,
a play request appears in Catalog with a fresh correlation id, and with Subscription's container
address as `source_ip`. That defeats "follow one click across services" for the most important
flow. The assumption is acceptable for this run. But the gap is noted only as a "change to
consider" in `docs/VERIFICATION.md`. It should also be in `docs/TECH_DEBT.md` or
`docs/KNOWN_LIMITATIONS.md`, so that it is not lost before the first `record` caller in Catalog.

### 9. nit: run records not yet complete
- No `docs/evidence/run-03-*.txt` yet.
- `docs/STATUS.md` is unchanged.
- `work/backlog.md` says `active`.

Run 02 did these in its closing "result, records" commit, so they are presumably still to come.
Listed so they are not forgotten.

## Checked and found correct
- **Filter order:** `@Order(HIGHEST_PRECEDENCE)`. The header is present on 401 responses from
  Spring Security, as shown live.
- **Header validation:** pattern `[A-Za-z0-9-]{1,64}`, which matches `correlation_id varchar(64)`.
- **Repository:** extends the bare `Repository` and declares only `save` and the page query.
  `AuditLogRepositoryTest` uses `getMethods()`, so it also covers inherited methods. Every
  `@Column` has `updatable = false`, so a re-`save` of an entry that has an id merges without
  issuing an UPDATE.
- **Entity and migration:** columns, types, lengths and nullability agree with each other. `TEXT`
  is used for the JSON columns, `datetime(6)` for the `Instant`, and `VARCHAR(20)` for the enum.
  All three `schema.sql` files match `V2`.
- **Auth `SecurityConfig`:** the `role` → `ROLE_<role>` converter only replaces the default
  `SCOPE_` mapping. Nothing in Auth used `SCOPE_` authorities, and the principal is still the
  `Jwt`. The permit rules for `/api/auth/*`, `/register`, `/login` and `/actuator/health` are
  unchanged.
- **Auth validation errors:** `@Valid @ModelAttribute` failures raise
  `MethodArgumentNotValidException`, which Auth's `GlobalExceptionHandler` already turns into 400
  `{"message":"Invalid input",...}`.
- **Frontend interceptor:** stateless, so it is thread-safe as a singleton. With no request it
  sends only a new UUID. The frontend makes no `@Async` or parallel calls, so
  `RequestContextHolder` is always the page's own thread.
- **`flow-check.sh`:** adds `check_correlation` only. No existing check is removed or weakened,
  and the base URLs come from the three `*_BASE_URL` variables.
- **AC-9:** no new dependency, and nothing calls `record`.
- **Records:** D-81 is consistent with assumptions.md. TD-11 and TD-12 are accurate. The
  walkthrough matches the code.
- **Tests:** every test has a Rule/Sends/Expects comment.

## Resolution (by the builder, after the review)
1. Fixed (blocker): `split(",", -1)` keeps empty entries, so a commas-only `X-Forwarded-For`
   falls back to the connecting address; new test `commasOnlyForwardedFor_fallsBackToRemoteAddr`
   in all three services; verified with curl on the rebuilt stack.
2. Fixed: `ClientCorrelationWiringTest` sends one call through each of the three real clients to
   a local JDK `HttpServer` and checks both headers and the shared id; deleting any
   `.requestInterceptor(...)` fails it.
3. Fixed: `listPage_asksNewestFirstAndCopiesEveryField` (every field, page numbers) and controller
   tests for the default page 0 / size 50 and the 400 for size 51, in all three services.
4. Fixed: the secret check now walks nested maps and lists; test `record_withNestedSecret_...`.
5. Fixed: a null actor or a null key throws `IllegalArgumentException`; test for the null actor.
6. Fixed: the source address is cut to 45 characters.
7. Fixed: Javadoc sentences on the helpers and the getters' purpose; step comments in the filter,
   `record`, `listPage` and the controller defaults.
8. Fixed: TD-13 records that Subscription → Catalog calls do not forward the headers.
9. Done in the closing step (evidence, STATUS, backlog).
