# Spec: 25-api-contract

SPEC-R2 9.1; REQ-MNT-004, 005; D-76 (bodies not compared). Every criterion traces to `idea.md`.

## Contract files (`docs/api/`)

| File | Shape |
|---|---|
| `auth.openapi.json`, `catalog.openapi.json`, `subscription.openapi.json` | JSON, `"openapi": "3.1.0"`, `info` (title, version `2.0.0`, description), `servers` (the local URL), `components.securitySchemes.bearerAuth` (`http`, `bearer`, `JWT`). `paths`: every path and method the service's controllers expose, including Auth's legacy `POST /register` and `POST /login`. Each operation has `operationId`, `summary`, `x-gameflix-access` (one of `PUBLIC`, `SIGNED_IN`, `ADMIN`, `SERVICE`, matching the service's `SecurityConfig`), `security` (`[]` when PUBLIC, else `[{"bearerAuth": []}]`), a `parameters` entry for each path variable, and `responses` with every status the endpoint can answer (each with a `description`). No request or response bodies (D-76). |

## Contract: the comparison helper (test sources, one copy per service)

`com.gameflix.<module>.ApiContract` in `src/test/java` (a final class with static methods; test-only,
so nothing ships in the JAR):

| Method | Behaviour |
|---|---|
| `static String key(String method, String path)` | `METHOD /path` with the method upper-cased and every path variable `{anything}` replaced by `{}`, so `{gameId}` and `{id}` compare equal. |
| `static Set<String> readContract(Path file)` | Reads the file with Jackson 3 (`tools.jackson.databind.ObjectMapper`); throws `IllegalStateException` naming the file when `openapi` is not `"3.1.0"`; returns `key(method, path)` for every operation under `paths` (only the HTTP method names `get`, `put`, `post`, `delete`, `patch`, `head`, `options`, `trace` count). |
| `static Set<String> readCode(RequestMappingHandlerMapping mapping)` | `key(method, pattern)` for every handler method's path patterns and HTTP methods; skips any pattern for which `ignored` is true. A mapping with no HTTP method throws `IllegalStateException` (every endpoint must name its method). |
| `static boolean ignored(String path)` | true for `/error` and for `/actuator` and anything under it. |
| `static List<String> differences(Set<String> code, Set<String> contract)` | Sorted messages: `"<key> is in the code but not in the contract"` and `"<key> is in the contract but not in the code"`; empty when equal. |

## Acceptance criteria

- **AC-1** Each of the three files parses as JSON and has `"openapi": "3.1.0"` (helper `readContract`; idea "Done when" 2).
- **AC-2** `ApiContractTest` in auth, catalog and subscription: a `@WebMvcTest` of all controllers with
  `@Import(SecurityConfig.class)` and every controller dependency a `@MockitoBean` (no database).
  It reads `../docs/api/<service>.openapi.json` (the test runs in the module folder) and the
  `requestMappingHandlerMapping` bean, and fails with the joined `differences` when they are not
  empty (idea "Behavior" 2; "Done when" 1).
- **AC-3** `ApiContractHelperTest` (each service): code `{GET /api/v1/games, GET /api/v1/genres}`
  vs contract `{GET /api/v1/games}` → exactly `"GET /api/v1/genres is in the code but not in the
  contract"`; code `{GET /api/v1/games}` vs contract `{GET /api/v1/games, GET /api/v1/unicorns}` →
  exactly `"GET /api/v1/unicorns is in the contract but not in the code"`; `key("get",
  "/api/v1/games/{gameId}")` equals `key("GET", "/api/v1/games/{id}")`; `readContract` on a small
  fixture file returns its pairs, and on a fixture with `"openapi": "3.0.3"` throws
  `IllegalStateException` (idea "Done when" 3).
- **AC-4** `ApiContractHelperTest`: `ignored` is true for `/error`, `/actuator` and
  `/actuator/health`, false for `/api/v1/games` (idea "Behavior" 4).
- **AC-5** Evidence: `docs/evidence/run-25-api-contract.txt` holds the Catalog `ApiContractTest`
  failing with `GET /api/v1/genres is in the code but not in the contract` after that path is
  removed from the file, then passing after it is restored (idea "Done when" 4).
- **AC-6** `docs/TECH_DEBT.md` has an entry: bodies are not compared; the helper is copied in
  three modules (idea "Done when" 5).
- **AC-7** `scripts/verify.sh` passes (full).
