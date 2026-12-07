# ADR-003: Server-rendered Thymeleaf frontend; token in an HttpOnly cookie

**Status:** Accepted by Debra 2026-12-03 (DECISION_LOG D-06 and D-49) · **Date:** 2026-12-02

## Context
The course requires Thymeleaf (A-06). The frontend must send `Authorization: Bearer` to the
services, redirect to sign-in on a 401, and show a graceful page on a 5xx (A-08). A token kept in
browser JavaScript (for example `localStorage`) can be stolen by any injected script.

## Decision
- The frontend is a Spring MVC + Thymeleaf application with no database and no Spring Security.
  It calls the services server-to-server with `RestClient`.
- After sign-in it stores the access token in a cookie `gf_token`: **HttpOnly** (no script can
  read it), **SameSite=Strict** (never sent with requests started by another site), `Path=/`,
  `Max-Age=900` (same lifetime as the token). Only the `TokenCookie` class touches it (rule E-8).
- On each request the frontend reads the cookie and adds `Authorization: Bearer <token>`.
- One `@ControllerAdvice` (`ServiceErrorHandler`): any 401 clears the cookie and redirects to
  `/login?expired`; any 5xx or unreachable service renders `error.html`.
- Role and region for display come from `GET /api/users/me`, not from decoding the token.

## Consequences
- + The token never reaches page scripts; Thymeleaf escapes all text by default.
- + The browser talks only to the frontend, so the services need no CORS rules for it.
- − Without HTTPS the cookie cannot be `Secure` (it would never be sent over http://localhost);
  HTTPS is a known limitation.
- − CSRF protection relies on SameSite=Strict alone (no CSRF tokens, because there is no Spring
  Security in the frontend). Modern browsers honour it; very old ones do not.
- − No refresh token: after 15 minutes the user signs in again. Refresh tokens would change only
  `TokenCookie` and the 401 handler.

## Update (2026-12-07, run 06)
The "no refresh token" consequence is repaid by ADR-006: a second cookie `gf_refresh` (7 days)
and `RefreshInterceptor` keep users signed in; `gf_token` now has Max-Age 840.
