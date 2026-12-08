# Walkthrough: the API contract check (run 25)

SPEC-R2 9.1; REQ-MNT-004, 005; D-76.

| Step | File · method | What happens |
|---|---|---|
| 1 | `docs/api/<service>.openapi.json` | Hand-written OpenAPI 3.1.0 file: every path and method, who may call it (`x-gameflix-access`: PUBLIC, SIGNED_IN, ADMIN or SERVICE, and `security`), path parameters and the response statuses. No bodies (D-76). |
| 2 | `ApiContractTest` (each service, `src/test/java`) | `@WebMvcTest` starts every controller with the real `SecurityConfig`; the services behind them are `@MockitoBean` mocks, so no database. Runs in `./mvnw verify`, so `scripts/verify.sh` and CI fail on drift. |
| 3 | `ApiContract.readContract` | Reads `../docs/api/<service>.openapi.json` with Jackson, refuses any `openapi` other than `3.1.0`, and turns each operation into a key such as `GET /api/v1/games/{}`. |
| 4 | `ApiContract.readCode` | Reads Spring's `requestMappingHandlerMapping` (every `@GetMapping`, `@PostMapping`, ...) into the same keys; `/error` and `/actuator/**` are skipped (`ignored`). |
| 5 | `ApiContract.key` | Upper-cases the method and writes each path variable as `{}`, so `{gameId}` and `{id}` are equal (compared by position). |
| 6 | `ApiContract.differences` | Lists `<key> is in the code but not in the contract` and `<key> is in the contract but not in the code`; the test fails with that list. |

Example: delete `/api/v1/genres` from `catalog.openapi.json` and `cd catalog-service && ./mvnw test
-Dtest=ApiContractTest` fails with `GET /api/v1/genres is in the code but not in the contract`
(`docs/evidence/run-25-api-contract.txt`).

When you add or remove an endpoint: change the controller and the service's file in `docs/api/` in
the same commit.

Tests: `ApiContractHelperTest` (10 per service: both messages, key, ignored paths, the 3.0.3 refusal, a repeated path, a mapping without a method),
`ApiContractTest` (1 per service).
