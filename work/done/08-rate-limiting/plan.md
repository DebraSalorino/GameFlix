# Plan: 08-rate-limiting

| Step | What | Files |
|---|---|---|
| 1 | `Clock` bean in the frontend; `RateLimiter` (sliding window, thread-safe). | `WebFrontendApplication`, new class |
| 2 | `TooManyAttemptsException`; `RateLimitInterceptor` (POST /login, POST /register); registered in `WebConfig`; 429 handler in `ServiceErrorHandler`; `too-many-attempts.html`. | web: 2 new classes, `WebConfig`, `ServiceErrorHandler`, template |
| 3 | Properties; `.env.example` (15, 30, 3); `compose.yaml`; `make-env.sh` writes 100 locally (D-87); `flow-check.sh` header names the values it needs. | config, scripts |
| 4 | Records: KNOWN_LIMITATIONS (in-memory, per container; APIs not limited), TECH_DEBT, walkthrough, VERIFICATION, CHANGELOG, STATUS, PROMPT_JOURNAL P-06. | records |
