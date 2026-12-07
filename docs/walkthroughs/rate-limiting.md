# Walkthrough: sign-in and registration limits (run 08)

SPEC-R2 section 5; REQ-SEC-007 to 009; D-72, D-87, D-88. All in `web-frontend`.

| Step | File · method | What happens |
|---|---|---|
| 1 | `WebConfig.addInterceptors` | `RateLimitInterceptor` runs before `/login` and `/register`, before `RefreshInterceptor`, so a refused attempt does not even refresh tokens. |
| 2 | `RateLimitInterceptor.preHandle` | GET passes. The path is read as Spring routes it (`UrlPathHelper`: decoded, `;...` removed), so `/login;x=1` counts as `/login`. POST `/login`: `wouldAllow` on `login-ip:<address>` (30 per 15 min) and on `login-account:<email, lower case, at most 254 chars>` (15 per 15 min); only if both pass are both counted with `tryAcquire`. POST `/register`: `register-ip:<address>` (3 per hour). |
| 3 | `RateLimiter.tryAcquire` | Per key, a queue of attempt times, changed only inside `ConcurrentHashMap.compute` (one thread at a time per key). Drops times older than the window (an attempt exactly one window old no longer counts); under the limit → records now (`Clock`) and allows; else refuses without recording. An empty queue is removed, and every 1000 calls a sweep removes keys with no attempt in the last hour, so memory does not grow without end. |
| 4 | over a limit | `RateLimiter.minutesUntilAllowed` (until the oldest counted attempt leaves the window, rounded up from milliseconds) → `TooManyAttemptsException`. `AccountPageController` and Auth's sign-in/registration are never called. |
| 5 | `ServiceErrorHandler.handleTooManyAttempts` | Status 429, `too-many-attempts.html`: "Too many attempts. Try again in {n} minutes." with the usual landmarks. |

Limits come from `gameflix.rate-limit.*` (defaults 15, 30, 3 = SRS; `.env.example` the same). For
local use `scripts/make-env.sh` writes 100 for each (D-87) because the flow check signs in often.
Counts live in memory (lost on restart, per container) and the services' APIs are not limited
(KNOWN_LIMITATIONS, TD-17). Tests: `RateLimiterTest`, `RateLimitWebTest`.
