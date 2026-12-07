# Walkthrough: key ids, the previous key, service tokens and profileId (run 04)

SPEC-R2 sections 3.3 to 3.6; D-71, D-82; JWT security memo recommendation 3.

## Signing (auth-service)
| Step | File · method | What happens |
|---|---|---|
| 1 | `SecurityConfig.jwtEncoder` | The encoder's key set holds one `OctetSequenceKey` labelled with `gameflix.jwt.key-id` (`JWT_KEY_ID`, default `k1`). |
| 2 | `TokenService.createToken` / `issueServiceToken` → `sign` | Header `alg` HS256 and `kid`; Nimbus picks the key whose id matches the `kid`. A service token has role `SERVICE`, `sub` = the user concerned, and lives 60 s. |

## Checking (catalog-service, subscription-service)
| Step | File · method | What happens |
|---|---|---|
| 1 | `SecurityConfig.jwtDecoder` | Builds `KeyIdJwtDecoder` from `JWT_SECRET` + `JWT_KEY_ID` and, if set, `JWT_PREVIOUS_SECRET` + `JWT_PREVIOUS_KEY_ID` (a previous secret without an id, or under 32 bytes, stops startup). |
| 2 | `KeyIdJwtDecoder.decode` | Reads the header's `kid` (`JWSObject.parse`). None or current id → current key; previous id with a previous key → previous key; anything else → `BadJwtException` → 401. Each inner `NimbusJwtDecoder` checks HS256 signature, `exp`, `nbf`, `iss`. |
| 3 | `SecurityConfig.currentUserConverter` | `CurrentUser.from(jwt)`: `sub`, `role`, `region`, and `profileId` (null without the claim); role → `ROLE_<role>`. Catalog now does this too (reverses D-39). |
| 4 | `SecurityConfig.securityFilterChain` | `/api/v1/internal/**` → `hasRole("SERVICE")`: USER 403, ADMIN 403, SERVICE allowed. No internal endpoint exists yet. |

## Jobs switch (auth-service, subscription-service)
`SchedulingConfig` (`@EnableScheduling`) exists only when `gameflix.jobs.enabled` is true
(`GAMEFLIX_JOBS_ENABLED`, default true; the auth test profile sets false). No job exists yet.

Rotation procedure: `docs/RUNBOOK.md`. Tests: `TokenServiceTest`, `KeyIdJwtDecoderTest`,
`InternalPathSecurityTest`, `CurrentUserTest`.
