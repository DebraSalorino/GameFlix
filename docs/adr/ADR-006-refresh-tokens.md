# ADR-006: Rotating refresh tokens in families

**Status:** Accepted in principle by Debra (D-65 reverses D-06; SPEC-R2 sections 4.3 and 8.1);
built by run 06 · **Date:** 2026-12-07

## Context
Release 1 had only a 15-minute access token: users were signed out every 15 minutes (D-06,
ADR-003). REQ-SEC-003 to 006 ask for refresh tokens with rotation and reuse detection. Access
tokens are checked by each service on its own (ADR-001), so they cannot be revoked; refresh
tokens can, because only the Auth Service accepts them.

## Decision
- At login the Auth Service also issues an **opaque refresh token**: 32 random bytes as Base64URL
  (43 characters), valid 7 days, in a new **family** (a random UUID). Only its **SHA-256 hash** is
  stored (`refresh_token`, `V5__refresh_token.sql`).
- `POST /api/v1/auth/refresh`: a valid, unused, unrevoked, unexpired token is marked used and
  exchanged for a new access token and a new refresh token **in the same family** (rotation).
- **Reuse detection:** presenting a token that was already used means two parties hold it; the
  whole family is revoked, so the attacker's and the user's tokens both stop working
  (REQ-SEC-005). Every refusal is the same 401 "Please sign in again".
- `POST /api/v1/auth/logout` revokes the family; always 204.
- Frontend: `gf_token` (Max-Age 840, one minute under the access token's life) and `gf_refresh`
  (7 days), both HttpOnly, SameSite=Strict, Path=/, no `Secure` (D-49). `RefreshInterceptor`
  refreshes before a page when only `gf_refresh` is left; a failed refresh clears both. All cookie
  handling stays in `TokenCookie` plus that interceptor (rule E-8).

## Consequences
- + Users stay signed in for up to 7 days of use; a stolen refresh token is detected on reuse.
- + A database copy of `refresh_token` cannot sign anybody in (hashes only).
- − Access tokens still cannot be revoked; they live up to 15 minutes after logout or a family
  revocation (ADR-001).
- − Two browser tabs refreshing at the same instant can look like reuse and sign the user out.
- Two requests using the **same** token at the same moment cannot both succeed: `refresh_token`
  has a `version` column (V6, optimistic locking); the losing save is treated as reuse and revokes
  the family (run 06 review). TD-14 to TD-16 list the remaining shortcuts.
- − Without HTTPS, cookies travel in clear text on the network (D-49).
