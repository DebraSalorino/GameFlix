# Result: 08-rate-limiting

**Status:** done · SPEC-R2 5; REQ-SEC-007 to 009; D-72, D-87 (Debra), D-88

## What was built
- Web frontend: `RateLimiter` (in-memory sliding window, per-key atomic updates, expired keys
  removed), `RateLimitInterceptor` on POST `/login` (15 per email, 30 per address, 15 min) and
  POST `/register` (3 per address per hour), `TooManyAttemptsException` → 429 page
  "Too many attempts. Try again in {n} minutes."; Auth is not called when over a limit.
- Settings: `RATE_LIMIT_*` with SRS defaults in properties, `.env.example` and Compose;
  `make-env.sh` writes 100 for all three locally (D-87).
- Tests: 224 → 239.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 69 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 22 passed, 0 failed, 0 skipped`.

## Known gaps
- In memory and per container; the services' own APIs are not limited (TD-17, KNOWN_LIMITATIONS).
- All browsers behind one address (the Compose gateway) share the per-address limit.

## Other ideas (not built)
- Limit Auth's `/api/auth/login` itself, or stop publishing the services' ports.
