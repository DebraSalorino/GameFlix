# ADR-008: Service tokens for calls with no signed-in user

**Status:** Proposed by Claude (chat) as D-71, pending Debra's review; first used by run 24
(account anonymization) · **Date:** 2026-12-07

## Context
Auth must sometimes call Catalog and Subscription when no user is signed in: the job that
anonymizes a deleted account after 14 days (SPEC-R2 4.6) has no user token to forward. Calls made
for a signed-in user (profile deletion, data export, deletion request) forward that user's own
token, so the other services only touch that user's rows (run 09, 23, 24). The services already
verify tokens themselves with the shared HS256 secret (ADR-001); there is no gateway and no
separate service credential.

## Decision
- **Auth signs a SERVICE token** (`TokenService.issueServiceToken(userId)`): role `SERVICE`,
  subject the user the call is about, lifetime 60 seconds, the same key and `kid` as user tokens.
- **Catalog and Subscription accept role SERVICE only on `/api/v1/internal/**`**, and those paths
  accept nothing else (USER and ADMIN get 403; rule E-7's tests show it). The internal endpoints are
  `DELETE /api/v1/internal/users/{userId}/data` in each service and Subscription's
  `GET /api/v1/internal/users/{userId}/renewing-subscription` (run 24).
- **The job asks first and changes its own rows last:** both internal deletes must succeed before
  Auth anonymizes the account; otherwise the account stays PENDING_DELETION and is tried again.

## Consequences
- + No new credential, secret or system (D-65); the token model stays the one Debra already explains.
- + A leaked SERVICE token works for at most 60 seconds and only on the internal paths.
- − Anyone with the shared secret can mint a SERVICE token: the trust model ADR-001 accepts.
- + The internal endpoints answer 403 when the path's user id is not the token's subject (run 24
  review), so a token minted for one user is good for that user only.
