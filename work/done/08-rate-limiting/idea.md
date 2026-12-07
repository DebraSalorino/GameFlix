# Rate limiting

## Goal
Limit login and registration attempts in the web application (REQ-SEC-007 to 009). SPEC-R2
section 5.

## Who it is for
The service's owners, protected from scripted guessing and bulk sign-ups.

## Behavior
- One class `RateLimiter` with `tryAcquire(key, limit, window)`: an in-memory sliding window
  using the injected `Clock`.
- Login: 15 attempts per submitted email per 15 minutes, 30 per source address per 15 minutes.
  The 16th login POST for `debra@example.test` inside 15 minutes → status 429 and a page saying
  "Too many attempts. Try again in 15 minutes." Auth is not called.
- Registration: 3 per source address per hour. The 4th → 429 with the minutes left.
- After the window passes, attempts work again.
- Limits come from `RATE_LIMIT_LOGIN_PER_ACCOUNT` (15), `RATE_LIMIT_LOGIN_PER_IP` (30),
  `RATE_LIMIT_REGISTER_PER_IP` (3).

## Out of scope
Limiting the services' own APIs. Persisting counts. Any gateway.

## Constraints
Lives only in `web-frontend`. The email key is lower-cased. `scripts/flow-check.sh` registers
several accounts, so Compose sets the register limit from `.env` and `flow-check.sh` documents
the value it needs; `scripts/make-env.sh` writes `RATE_LIMIT_REGISTER_PER_IP=100` for local
use, while `.env.example` and the property default stay at 3. Record the in-memory and
per-container limits in `KNOWN_LIMITATIONS.md` and `TECH_DEBT.md` (D-72).

## Depends on
01-safety-net.

## Done when
1. `scripts/verify.sh` passes.
2. `RateLimiter` tests with a fixed `Clock`: 15 pass and the 16th fails; after 15 minutes it
   passes again; two keys do not affect each other.
3. A controller test proves the 4th registration from one address is 429 and the Auth client
   is never called.
4. A controller test proves the 16th login for one email is 429.
5. The 429 page keeps the landmarks and states the minutes left in text.
