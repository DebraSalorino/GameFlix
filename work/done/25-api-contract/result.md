# Result: 25-api-contract

**Done.** `docs/api/auth.openapi.json` (23 operations, including the legacy `/register` and
`/login`), `catalog.openapi.json` (24) and `subscription.openapi.json` (26) describe every path and
method, who may call it (`x-gameflix-access` and `security`) and its response statuses, as OpenAPI
3.1.0 without bodies (D-76). `ApiContractTest` in each service (web slice, no database) compares the
file with Spring's controller mappings and fails `./mvnw verify` on drift, naming each path "in the
code but not in the contract" or "in the contract but not in the code". (D-108)

- Tests: `ApiContractHelperTest` 10 and `ApiContractTest` 1 per service; seen failing before the
  helper and the files existed.
- Evidence: `docs/evidence/run-25-api-contract.txt` (Catalog test fails on a removed
  `GET /api/v1/genres`, passes once restored).
- Final `scripts/verify.sh` (full): PASS, `TOTAL: 143 passed, 0 failed`, `VERIFY FULL: PASS`.
- Review: no blocker, no should-fix; 5 nits, all fixed (`review.md`).

## Known gaps
- Bodies, statuses and access rules in the files are not checked by a test (TD-26).
- The helper is copied in three modules (TD-26).

## Other ideas (not built)
- A security test per contract operation that checks `x-gameflix-access` (401/403 per role).
