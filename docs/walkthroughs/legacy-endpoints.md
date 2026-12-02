# Walkthrough: legacy `POST /register` and `POST /login` (M-02)

The course imposes this contract (SRS REQ-ACC-012 to 016, decision D-17). SPEC: docs/SPEC.md
section 5, "Legacy endpoints". Neither endpoint returns a token.

## `POST /register` with `{"username":"legacy_user","password":"correct-horse-battery"}`

| Step | File · method | What happens |
|---|---|---|
| 1 | `SecurityConfig.securityFilterChain` | `POST /register` is `permitAll()`. |
| 2 | `dto/LegacyRegisterRequest` + `@Valid` | Username must match `^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$`; password 12 to 64 characters. Failure → 400 `{"message":"Invalid input","errors":{...}}`. |
| 3 | `LegacyAuthController.register` | Calls the service, then returns 200 `{"message":"User registered successfully"}` (`dto/MessageResponse`). |
| 4 | `AuthService.legacyRegister` | Hashes the password with bcrypt and saves `User(username, null, hash, "US", Role.USER)`: no email, region US. No "does it exist?" pre-check. |
| 5 | MySQL `uk_users_username` | A duplicate username (any letter case, because the column collation ignores case) makes the insert fail with `DataIntegrityViolationException`. |
| 6 | `GlobalExceptionHandler.handleDuplicate` | Sees the request path is `/register` and the constraint is `uk_users_username`, so returns 409 `{"message":"Username already exists"}`. The same constraint on `/api/auth/register` gives "Username already taken". |

## `POST /login` with `{"username","password"}`

| Step | File · method | What happens |
|---|---|---|
| 1 | `LegacyAuthController.login` | No `@Valid`: a missing field must give 401, not 400 (D-30). |
| 2 | `AuthService.legacyLogin` | Looks the user up with `UserRepository.findByUsername` (only when a username was sent). Runs exactly **one** bcrypt comparison: against the stored hash, or against the dummy hash when the username is unknown, so timing does not reveal which usernames exist. Any failure throws `InvalidCredentialsException`. |
| 3 | `GlobalExceptionHandler.handleInvalidCredentials` | Path is `/login`, so 401 `{"message":"Invalid username or password"}`. |
| 4 | success | 200 `{"message":"Login successful"}`. |

Why the 409 is acceptable: the course contract requires it, and it reveals nothing the main
registration does not already reveal. Login keeps one generic 401.

Evidence: `docs/evidence/phase-1.txt` (byte-for-byte curl). Tests: the four `legacy...` tests in
`AuthApiTests`; `AuthServiceTest.legacyRegister_...` and `legacyLogin_unknownUsername_...`.
