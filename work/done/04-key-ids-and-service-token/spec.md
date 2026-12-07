# Spec: 04-key-ids-and-service-token

SPEC-R2 sections 3.3 to 3.6 (JWT memo recommendation 3; D-71). Every criterion traces to `idea.md`.

## Contract (names the tests use)

| Where | Shape |
|---|---|
| Auth `TokenService` | Constructor `TokenService(JwtEncoder jwtEncoder, long ttlSeconds, String keyId)` (`@Value` `gameflix.jwt.ttl-seconds` and `gameflix.jwt.key-id`). `createToken(User)` writes header `kid` = keyId (other claims unchanged). New `String issueServiceToken(Long userId)`: claims `iss`=`gameflix-auth`, `sub`=userId, `role`=`SERVICE`, `iat`, `exp`=`iat`+60 s; header `alg` HS256, `kid`. |
| Auth properties | `gameflix.jwt.key-id=${JWT_KEY_ID:k1}`. |
| Catalog and Subscription `KeyIdJwtDecoder implements JwtDecoder` (base package) | Constructor `KeyIdJwtDecoder(SecretKey currentKey, String currentKeyId, SecretKey previousKey, String previousKeyId)`; `previousKey` and `previousKeyId` may be null (no previous key). `decode(token)`: reads the header's `kid`; no `kid` or `kid` = currentKeyId → checked with the current key; `kid` = previousKeyId and a previous key is configured → checked with the previous key; anything else → throws `org.springframework.security.oauth2.jwt.BadJwtException`. Both inner decoders are `NimbusJwtDecoder` (HS256) with `JwtValidators.createDefaultWithIssuer("gameflix-auth")` (signature, `exp`, `iss`). An unreadable token also throws `BadJwtException`. |
| Catalog and Subscription `SecurityConfig` | `jwtDecoder` bean returns a `KeyIdJwtDecoder` built from `gameflix.jwt.secret` + `gameflix.jwt.key-id` (`${JWT_KEY_ID:k1}`) and `gameflix.jwt.previous-secret` + `gameflix.jwt.previous-key-id` (`${JWT_PREVIOUS_SECRET:}`, `${JWT_PREVIOUS_KEY_ID:}`; blank = none; a previous secret without an id, or shorter than 32 bytes, stops startup). `/api/v1/internal/**` → `hasRole("SERVICE")` (before the other rules). |
| Catalog `CurrentUser` (new) and Subscription `CurrentUser` | `record CurrentUser(Long userId, String role, String region, Long profileId)` plus a 3-argument constructor `(userId, role, region)` that sets `profileId` null; `static CurrentUser from(Jwt jwt)` reads `profileId` (null when the claim is absent). Catalog's security converter builds a `CurrentUser` principal like Subscription's (role → `ROLE_<role>`). |
| Jobs switch (Auth and Subscription) | Properties `gameflix.jobs.enabled` (default true, `${GAMEFLIX_JOBS_ENABLED:true}`) and `gameflix.jobs.interval-seconds` (60). A `SchedulingConfig` class with `@Configuration`, `@EnableScheduling` and `@ConditionalOnProperty(name = "gameflix.jobs.enabled", havingValue = "true", matchIfMissing = true)`. The auth test profile sets `gameflix.jobs.enabled=false`. No job exists yet. |
| Environment | `.env.example`, `compose.yaml` (auth: `JWT_KEY_ID`; catalog and subscription: all three) and `scripts/make-env.sh` gain `JWT_KEY_ID` (k1), `JWT_PREVIOUS_SECRET` and `JWT_PREVIOUS_KEY_ID` (blank). `make-env.sh` appends missing non-secret keys to an existing `.env` without printing it. |
| Runbook | `docs/RUNBOOK.md` with a "Rotating the signing key" section (move current secret and id to PREVIOUS, set a new secret and id, restart all services, remove the previous key after 15 minutes). |

## Acceptance criteria

| # | Criterion | Traces to |
|---|---|---|
| AC-1 | A token issued by `TokenService.createToken` has header `kid` = `k1` (default) and all its previous claims. | Behavior 1; Done when 2 |
| AC-2 | In Catalog and Subscription, `KeyIdJwtDecoder` accepts a token signed with the current secret and `kid` = current id, and one with no `kid`. | Behavior 2; Done when 3 |
| AC-3 | With previous id `k0` configured, a token signed with the `k0` secret and `kid: k0` is accepted. | Behavior 2 example; Done when 3 |
| AC-4 | `kid: zzz` → `BadJwtException` (401); a `k0` token when no previous key is configured → `BadJwtException`; an expired token or a wrong `iss` is still refused. | Failure cases; Done when 3 |
| AC-5 | `/api/v1/internal/x` in Catalog and Subscription: USER → 403, ADMIN → 403, SERVICE → passes security (404, no endpoint). | Behavior 4; Done when 4 |
| AC-6 | `issueServiceToken(5)` → role `SERVICE`, `sub` "5", `exp` = `iat` + 60 s, header `kid`. | Behavior 5; Done when 5 |
| AC-7 | `CurrentUser.from(jwt)` in Catalog and Subscription: `profileId` null without the claim, 5 with `profileId: 5`. | Behavior 3; Done when 6 |
| AC-8 | The two job properties exist in Auth and Subscription with comments; `SchedulingConfig` is conditional on `gameflix.jobs.enabled`; tests run with it false. | Behavior 6 |
| AC-9 | `.env.example`, `compose.yaml`, `make-env.sh` carry the three new variables; `docs/RUNBOOK.md` has the rotation steps. | Constraints; Done when 7 |
| AC-10 | Live: a token from `POST /api/auth/login` has `kid` `k1` and still works on Catalog and Subscription; `scripts/verify.sh` passes. | Done when 1 |
