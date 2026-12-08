# Assumptions: 25-api-contract

1. **The helper lives in test sources** (`src/test/java`, one copy per service): only tests use it,
   so nothing ships in the JARs; the copy is recorded as TD-26 (the modules share no code).
2. **Access values:** `PUBLIC`, `SIGNED_IN` (USER or ADMIN token: `anyRequest().hasAnyRole`),
   `ADMIN`, `SERVICE`; rules finer than that (own account only, token user = `{userId}`) are in the
   operation's `description`.
3. **Statuses listed** are what the code answers on purpose; 500 is never listed. 401 on a public
   path with a bad token is listed only for `GET /api/v1/plans`, where a token is optional by design.
   Some statuses are inferred from the exception handlers (409 on concurrent change for admin region
   and subscription changes, 400 for a non-numeric id in Auth, 409 "Choose a profile first" on
   `POST /api/v1/sessions`). None of this is tested (D-76, TD-26).
4. **A mapping with no HTTP method fails the test** (it would answer every method; the contract
   cannot describe that). None exists today.
5. **Tests written first and seen failing** (compile errors on `ApiContract` only); then the
   contract test failed only on the missing files.
