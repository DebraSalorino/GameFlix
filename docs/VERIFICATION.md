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
