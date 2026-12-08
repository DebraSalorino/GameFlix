# Plan: 25-api-contract

1. Acceptance tests (subagent, from spec.md): `ApiContractTest` and `ApiContractHelperTest` in
   auth-service, catalog-service and subscription-service `src/test/java`. Confirm they fail
   (no `ApiContract` yet). Commit.
2. The helper `ApiContract.java` in each module's `src/test/java` (test-only; Jackson 3 and
   Spring's `RequestMappingHandlerMapping`, both already on the test classpath). Helper tests pass;
   contract tests fail because `docs/api/` is missing.
3. `docs/api/auth.openapi.json`, `catalog.openapi.json`, `subscription.openapi.json`. All three
   contract tests pass. `scripts/verify.sh quick`. Commit.
4. Evidence: remove `GET /api/v1/genres` from the Catalog file, run the Catalog test (fails, names
   it), restore, run again (passes); save in `docs/evidence/run-25-api-contract.txt`.
5. Records: `docs/TECH_DEBT.md` (bodies not compared, helper copied three times),
   `docs/VERIFICATION.md`, walkthrough `docs/walkthroughs/api-contract.md`, CHANGELOG, module
   READMEs (how to update the contract), DECISION_LOG for any assumption.
6. Full verify, independent review, fixes, result.md, STATUS, backlog, merge.
