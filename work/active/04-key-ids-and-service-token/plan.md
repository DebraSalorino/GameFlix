# Plan: 04-key-ids-and-service-token

| Step | What | Files |
|---|---|---|
| 1 | Auth `TokenService`: `kid` header from `gameflix.jwt.key-id`; `issueServiceToken(userId)`. Property with comment. | `auth-service/.../TokenService.java`, `application.properties` |
| 2 | `KeyIdJwtDecoder` in Catalog and Subscription; `SecurityConfig.jwtDecoder` builds it from the current and optional previous secret; `/api/v1/internal/**` → SERVICE. Properties with comments. | 2 × new class, 2 × `SecurityConfig`, 2 × `application.properties` |
| 3 | `CurrentUser` gains `profileId` (Subscription) and is created in Catalog; Catalog's converter returns a `CurrentUser` principal. | 2 × `CurrentUser`, `catalog .../SecurityConfig` |
| 4 | Jobs switch: `SchedulingConfig` + two properties in Auth and Subscription; auth test profile turns it off. | 2 × new class, properties |
| 5 | `.env.example`, `compose.yaml`, `scripts/make-env.sh` (append missing non-secret keys), `docs/RUNBOOK.md`. | env, compose, script, runbook |
| 6 | Quick verify per step; full verify; review; records (ADR-001 note, walkthrough, VERIFICATION, CHANGELOG, STATUS). | records |
