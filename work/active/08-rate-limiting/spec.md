# Spec: 08-rate-limiting

SPEC-R2 section 5; REQ-SEC-007 to 009; D-72; Debra's D-87 (local limits). Every criterion
traces to `idea.md`.

## Contract (names the tests use), all in `web-frontend`, package `com.gameflix.web`

| Type | Shape |
|---|---|
| `Clock` bean | `WebFrontendApplication` gains `@Bean Clock clock()` returning `Clock.systemUTC()`. |
| `RateLimiter` (`@Component`) | Constructor `RateLimiter(Clock clock)`. `boolean tryAcquire(String key, int limit, Duration window)`: in-memory sliding window; forgets attempts older than `window` (an attempt exactly `window` old no longer counts); if fewer than `limit` remain, records this attempt at `clock.instant()` and returns true; otherwise records nothing and returns false. `long minutesUntilAllowed(String key, Duration window)`: whole minutes, rounded up and at least 1, until the oldest counted attempt of `key` leaves the window. Thread-safe. |
| `TooManyAttemptsException` | `RuntimeException` with constructor `TooManyAttemptsException(long minutes)` and getter `getMinutes()`. |
| `RateLimitInterceptor implements HandlerInterceptor` (`@Component`) | Constructor `RateLimitInterceptor(RateLimiter rateLimiter, int loginPerAccount, int loginPerIp, int registerPerIp)` (`@Value` of `gameflix.rate-limit.login-per-account`, `login-per-ip`, `register-per-ip`). `preHandle` acts only on **POST**: for `/login`, key `"login-account:" + email.trim().toLowerCase(Locale.ROOT)` (only when the `email` parameter is not blank) with `loginPerAccount` per 15 minutes, then key `"login-ip:" + request.getRemoteAddr()` with `loginPerIp` per 15 minutes; for `/register`, key `"register-ip:" + request.getRemoteAddr()` with `registerPerIp` per 60 minutes. Over a limit → throws `TooManyAttemptsException(minutesUntilAllowed)` so the controller (and Auth) is never reached; otherwise returns true. |
| `WebConfig` | also registers `RateLimitInterceptor` for the paths `/login` and `/register`. |
| `ServiceErrorHandler` | `@ExceptionHandler(TooManyAttemptsException.class)`: status 429, model `minutes` and `signedIn`, view `too-many-attempts`. |
| `templates/too-many-attempts.html` | header/nav/main/footer landmarks; text "Too many attempts. Try again in {n} minutes." (`n` = minutes; "1 minute" for 1); a link home. |
| Properties | `gameflix.rate-limit.login-per-account=${RATE_LIMIT_LOGIN_PER_ACCOUNT:15}`, `gameflix.rate-limit.login-per-ip=${RATE_LIMIT_LOGIN_PER_IP:30}`, `gameflix.rate-limit.register-per-ip=${RATE_LIMIT_REGISTER_PER_IP:3}`, each commented. |
| Environment (D-87) | `.env.example` and `compose.yaml` (web-frontend) carry the three variables at the SRS values 15, 30, 3. `scripts/make-env.sh` writes `RATE_LIMIT_LOGIN_PER_ACCOUNT=100`, `RATE_LIMIT_LOGIN_PER_IP=100`, `RATE_LIMIT_REGISTER_PER_IP=100` for local use (and appends them to an existing `.env` if missing). `scripts/flow-check.sh` states in its header which values it needs. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | `RateLimiter`: with limit 15 per 15 minutes, 15 attempts pass and the 16th fails; 15 minutes after the first attempt it passes again; two keys do not affect each other; `minutesUntilAllowed` gives the minutes left. | Behavior 1, 4; Done when 2 |
| AC-2 | The 4th `POST /register` from one address within an hour → 429, the page states the minutes left, and `AuthClient.register` is never called. | Behavior 3; Done when 3 |
| AC-3 | The 16th `POST /login` for `debra@example.test` within 15 minutes → 429 with "Too many attempts. Try again in 15 minutes."; Auth not called. The email key ignores letter case. The 31st login from one address (different emails) → 429. | Behavior 2; Done when 4 |
| AC-4 | The 429 page keeps the landmarks and states the minutes in text. | Done when 5 |
| AC-5 | Limits come from the three variables (defaults 15, 30, 3 in properties and `.env.example`); `make-env.sh` writes high local values (D-87); `scripts/verify.sh` passes. | Behavior 5; Constraints; Done when 1 |
