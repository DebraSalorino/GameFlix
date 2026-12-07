# Walkthrough: sign-in and registration limits (run 08)

SPEC-R2 section 5; REQ-SEC-007 to 009; D-72, D-87, D-88. All in `web-frontend`.

| Step | File · method | What happens |
|---|---|---|
| 1 | `WebConfig.addInterceptors` | `RateLimitInterceptor` runs before `/login` and `/register` (after `RefreshInterceptor`). |
| 2 | `RateLimitInterceptor.preHandle` | GET passes. POST `/login`: key `login-account:<email in lower case>` (15 per 15 min, `RATE_LIMIT_LOGIN_PER_ACCOUNT`), then `login-ip:<address>` (30 per 15 min). POST `/register`: `register-ip:<address>` (3 per hour). |
| 3 | `RateLimiter.tryAcquire` | Per key, a queue of attempt times. Drops times older than the window (an attempt exactly one window old no longer counts); under the limit → records now (`Clock`) and allows; else refuses without recording. Synchronized per key. |
| 4 | over a limit | `RateLimiter.minutesUntilAllowed` (until the oldest counted attempt leaves the window, rounded up) → `TooManyAttemptsException`. `AccountPageController` and Auth are never called. |
| 5 | `ServiceErrorHandler.handleTooManyAttempts` | Status 429, `too-many-attempts.html`: "Too many attempts. Try again in {n} minutes." with the usual landmarks. |

Limits come from `gameflix.rate-limit.*` (defaults 15, 30, 3 = SRS; `.env.example` the same). For
local use `scripts/make-env.sh` writes 100 for each (D-87) because the flow check signs in often.
Counts live in memory (lost on restart, per container) and the services' APIs are not limited
(KNOWN_LIMITATIONS, TD-17). Tests: `RateLimiterTest`, `RateLimitWebTest`.
