# Walkthrough: register with a region, sign in, read the account (M-01)

One request traced end to end through `auth-service`. SPEC items: M-01 (docs/SPEC.md section 5).

## 1. `POST /api/auth/register` with `{"username","email","password","region":"EU"}`

| Step | File · method | What happens | SPEC |
|---|---|---|---|
| 1 | Spring Security filter chain (`SecurityConfig.securityFilterChain`) | The path is in the `permitAll()` list, so no token is needed. | section 4 |
| 2 | `dto/RegisterRequest` | Spring builds the record from the JSON. `@Valid` checks: username pattern, email shape, password 12 to 64, and `region` must be `US`, `EU` or `UK` if present (`@Pattern`). A broken rule throws `MethodArgumentNotValidException`. | section 5 |
| 3 | `GlobalExceptionHandler.handleValidation` | (only on a broken rule) returns 400 `{"message":"Invalid input","errors":{"region":"must be US, EU or UK"}}`. | section 4 |
| 4 | `AuthController.register` | Passes the record to the service and wraps the result in 201. | M-01 |
| 5 | `AuthService.register` | Lower-cases the email, hashes the password with bcrypt (strength 12), uses `US` when no region was sent, creates `new User(username, email, hash, region, Role.USER)` and calls `saveAndFlush`. | section 5 |
| 6 | `UserRepository.saveAndFlush` → MySQL `auth.users` | Inserts the row. A taken username or email breaks a unique key and throws `DataIntegrityViolationException` → `GlobalExceptionHandler.handleDuplicate` → 409. | section 5 |
| 7 | `dto/UserResponse.from` | Copies id, username, email, role, **region**, createdAt into the response. No password field exists. | section 5 |

## 2. `POST /api/auth/login` with `{"email","password"}`

| Step | File · method | What happens | SPEC |
|---|---|---|---|
| 1 | `AuthService.login` | Finds the user by email; runs exactly one bcrypt comparison (against a dummy hash if the email is unknown). Any failure throws `InvalidCredentialsException` → 401 `{"message":"Invalid email or password"}`. | A-07 |
| 2 | `TokenService.createToken` | Signs an HS256 JWT with claims `iss`=`gameflix-auth`, `sub` (user id), `role`, **`region`**, `iat`, `exp` = `iat` + 900. | section 4 |
| 3 | `AuthController.login` | Returns 200 `{"accessToken","tokenType":"Bearer","expiresIn":900}`. | M-01 |

## 3. `GET /api/users/me` with `Authorization: Bearer <token>`

| Step | File · method | What happens | SPEC |
|---|---|---|---|
| 1 | Spring Security + `SecurityConfig.jwtDecoder` | Checks the signature, `exp` and `iss`; a bad token gets 401 before any controller. | section 4 |
| 2 | `UserController.me` | Reads the user id from `sub`, loads the user through `AuthService.findUserById`, returns `UserResponse` including **region**. | section 5 |

## Administrator account (`DataSeeder.run`, M-07)
At startup, if `ADMIN_EMAIL` and `ADMIN_PASSWORD` are both set and no user has that email, it
saves `User("admin", email, bcrypt(password), "US", Role.ADMIN)`. Neither value is logged.

Evidence: `docs/evidence/phase-1.txt`. Tests: `AuthApiTests.register_success_returns201_withoutPassword`
(region EU), `register_invalidInput_returns400` (region XX), `login_success_...` (region claim),
`me_validToken_...` (region in /me), `AuthServiceTest.register_normalizesEmail_...` (default US).
