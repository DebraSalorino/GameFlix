# Key ids, profile claim, service role, jobs switch

## Goal
Lay four small foundations from SPEC-R2 sections 3.3 to 3.6: signing-key ids so the secret can
be rotated, a nullable `profileId` in each service's `CurrentUser`, a SERVICE role for calls
with no user, and the on/off switch for scheduled jobs.

## Who it is for
Later runs (profiles, deletion, renewal) and whoever rotates the signing key.

## Behavior
- Auth writes `kid` = `JWT_KEY_ID` (default `k1`) in the token header.
- Catalog and Subscription accept `kid` = current key, or the previous key when
  `JWT_PREVIOUS_SECRET` and `JWT_PREVIOUS_KEY_ID` are set. No `kid` → checked with the current
  key. Example: with previous id `k0` configured, a token signed with the `k0` secret and
  header `kid: k0` is accepted.
- Failure cases: `kid: zzz` → 401; a `k0` token when no previous key is configured → 401;
  expired or wrong `iss` → 401 as today.
- `CurrentUser` in Catalog (new) and Subscription gains `profileId` (null when the claim is
  absent). No endpoint uses it yet.
- `/api/v1/internal/**` in Catalog and Subscription requires role SERVICE: USER → 403, ADMIN →
  403, SERVICE → passes security (404, since no endpoint exists yet).
- Auth's `TokenService` gains `issueServiceToken(userId)`: role SERVICE, `exp` 60 seconds.
- `gameflix.jobs.enabled` (default true, false in tests) and
  `gameflix.jobs.interval-seconds` (60) exist in Subscription and Auth with `@EnableScheduling`
  behind the switch. No job exists yet.

## Out of scope
Profiles, any internal endpoint, any job. Asymmetric keys.

## Constraints
One small `JwtDecoder` that reads the header and delegates to one of two `NimbusJwtDecoder`s;
no third-party JWT library. New variables go in `.env.example`, `compose.yaml` and
`scripts/make-env.sh`. `docs/RUNBOOK.md` is created with "Rotating the signing key".

## Depends on
01-safety-net.

## Done when
1. `scripts/verify.sh` passes.
2. A test decodes an issued token and finds `kid` = `k1` in the header.
3. Tests in Catalog and Subscription cover: current key accepted, previous key accepted when
   configured, unknown `kid` 401, previous key 401 when not configured.
4. Tests in Catalog and Subscription prove `/api/v1/internal/x` is 403 for USER and for ADMIN.
5. A test proves a service token has role SERVICE and expires 60 seconds after `iat`.
6. A test proves `CurrentUser.profileId` is null without the claim and 5 with `profileId: 5`.
7. `docs/RUNBOOK.md` has the rotation steps.
