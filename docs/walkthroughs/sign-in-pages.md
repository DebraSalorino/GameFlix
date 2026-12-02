# Walkthrough: register, sign in, the cookie, and the 401 redirect (M-01, A-08, E-8)

SPEC: docs/SPEC.md section 8, "Sign-in state". The Auth endpoints are traced in
`register-and-sign-in.md`.

## `POST /register` (form: username, email, password, region)
1. `AccountPageController.register` → `AuthClient.register` → POST `{AUTH_BASE_URL}/api/auth/register` as JSON.
2. 201 → `redirect:/login?registered` (login page shows "Your account was created").
3. 400 → `HttpClientErrorException.BadRequest`; `getResponseBodyAs(ApiError.class)` reads
   `{"message":"Invalid input","errors":{...}}`; `showRegisterFormAgain` puts `fieldErrors` in the
   model; `register.html` shows each message under its own field (`invalid-feedback`, tied by
   `aria-describedby`). The password is never sent back to the page.
4. 409 → the service's message ("Email already registered") above the form.

## `POST /login` (form: email, password)
1. `AccountPageController.login` → `AuthClient.login` → POST `/api/auth/login` → `TokenResult`.
2. 401 → caught **here** (so it is not treated as "session expired"): `login.html` shows the
   generic "Invalid email or password" under the fields.
3. 200 → `TokenCookie.write` adds `Set-Cookie: gf_token=<jwt>; Path=/; Max-Age=900; HttpOnly;
   SameSite=Strict` → `redirect:/`. The token is never put on a page.

## Every later page
`TokenCookie.read` returns the token; each client sends `Authorization: Bearer <token>`.

## Any 401 from a service (expired or invalid token) — A-08
`RestClient` throws `HttpClientErrorException.Unauthorized` → `ServiceErrorHandler.handleUnauthorized`
→ `TokenCookie.clear` (`gf_token=; Max-Age=0`) → `redirect:/login?expired` ("Your session has ended").

## Any 5xx or unreachable service — A-08
`HttpServerErrorException` / `ResourceAccessException` → `ServiceErrorHandler.handleServiceDown`
→ status 503 and `error.html` with a plain message and "Back to the catalog".

## `POST /logout`
`TokenCookie.clear` → `redirect:/`. It is a POST form so another site cannot sign the user out with a link.

Rule E-8: only `TokenCookie` touches the cookie; refresh tokens later change only it and the 401
handler. Tests: `ServiceErrorHandlerTest` (401 redirect and cookie cleared, 503 error page, cookie
attributes). Evidence: `docs/evidence/phase-4.txt`.
