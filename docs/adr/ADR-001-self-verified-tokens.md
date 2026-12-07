# ADR-001: Services verify the JWT themselves with a shared secret

**Status:** Accepted by Debra 2026-12-03 (DECISION_LOG D-10) · **Date:** 2026-12-02

## Context
GameFlix has three API services (Auth, Catalog, Subscription) and a frontend. Catalog and
Subscription must know who is calling (user id, role, region) on protected requests. The
architecture document's token note puts `region` in the token. Calling Auth on every request
would make Auth a single point of failure and add a network hop to every page.

## Decision
- Auth signs an HS256 JWT with claims `iss`=`gameflix-auth`, `sub` (user id), `role`, `region`,
  `iat`, `exp` = `iat` + 900 seconds, using `JWT_SECRET` (Base64, ≥ 32 bytes).
- Catalog and Subscription are OAuth2 resource servers with a `JwtDecoder` built from the same
  `JWT_SECRET`. They check signature, `exp` and `iss`, and never call Auth. Each refuses to start
  without the secret.
- Subscription forwards the caller's own `Authorization` header when it asks Catalog for a game's
  access rules, so Catalog checks the same token.
- In Subscription the claims are read in one place, `CurrentUser.from(jwt)` (rule E-1).

## Consequences
- + No call to Auth per request; Auth can be down while browsing and playing still work.
- + One small, explainable mechanism (Spring Security's resource server) in each service.
- − Every service holding the secret could also *sign* tokens: a leak of any service's
  environment is a leak of the signing key. Asymmetric keys (RS256: Auth signs with a private key,
  the others verify with the public key) would remove that; deferred with key rotation.
- − A token stays valid for up to 15 minutes after a role change or account deletion (no
  revocation list). Short lifetime is the mitigation.
- − Rotating the secret means restarting all three services together (signing-key rotation is a
  known limitation).

## Update (2026-12-07, run 04, SPEC-R2 3.3 to 3.5)
- Every token header now carries `kid` (`JWT_KEY_ID`, default `k1`). Catalog and Subscription
  check tokens with `KeyIdJwtDecoder`, which accepts the current key or, during a rotation, the
  previous one (`JWT_PREVIOUS_SECRET`, `JWT_PREVIOUS_KEY_ID`); an unknown `kid` is 401. The
  services are still restarted together, but users are no longer signed out of Catalog and
  Subscription by a rotation (`docs/RUNBOOK.md`).
- Auth can sign a 60-second SERVICE token for calls with no user (D-71); only
  `/api/v1/internal/**` accepts it — every other authenticated path requires USER or ADMIN.

