# API contract files and drift test

## Goal
Keep an OpenAPI 3.1 description of each service's API and fail the build when the code and
the description drift apart (REQ-MNT-004, 005). SPEC-R2 section 9.1.

## Who it is for
Anyone integrating with or reviewing the services.

## Behavior
- `docs/api/auth.openapi.json`, `catalog.openapi.json`, `subscription.openapi.json`: every
  path and method the service exposes (including the legacy `/register` and `/login`), who may
  call it, and its response statuses.
- `ApiContractTest` in each service loads the file with Jackson and reads the controller
  mappings from Spring. It passes when the two sets of path-and-method pairs are equal.
- Failure cases: remove `GET /api/v1/genres` from the Catalog file → the test fails and names
  `GET /api/v1/genres` as "in the code but not in the contract". Add a made-up
  `GET /api/v1/unicorns` to the file → it fails with "in the contract but not in the code".
- `/actuator/**` and Spring's error path are ignored.

## Out of scope
Comparing request or response bodies (D-76). Generating the file from code. Client
generation. A contract for the frontend's pages.

## Constraints
No new dependency. A web-slice test (no database). Path variables are compared by position,
so `{gameId}` and `{id}` count as equal.

## Depends on
22-audit-viewer, 24-account-deletion.

## Done when
1. `scripts/verify.sh` passes with all three contract tests green.
2. Each OpenAPI file parses as JSON and declares `"openapi": "3.1.0"`.
3. A test of the comparison helper proves both failure messages above with small fixtures.
4. Evidence: the saved output of the Catalog test failing after one path is removed, then
   passing after it is restored.
5. `docs/TECH_DEBT.md` records that bodies are not compared.
