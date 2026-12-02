# Verification notes

Each significant generated component, the test that exercises it, and one change Debra might
consider when reviewing it.

| Component | Test that exercises it | One change to consider |
|---|---|---|
| `auth-service/` (copied, unchanged in phase 0) | `AuthApiTests` (12), `AuthServiceTest` (5) | none yet |
| `docker/mysql-init/01-schemas.sh` | Indirectly: the auth tests connect as `gameflix_auth` to `auth_test` | Give each account only `SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES` instead of `ALL`. |
