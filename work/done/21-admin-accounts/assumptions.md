# Assumptions: 21-admin-accounts

1. **Account status is derived, not stored:** LOCKED while `lockedUntil` is after now, else ACTIVE.
   Accounts have no stored status yet (run 24 may add deletion states).
2. **Search** trims the text, needs 2 characters, returns up to 20 accounts oldest first; Spring
   Data's `Containing` escapes `%` and `_`, so they are searched literally.
3. **A region change to the same region** changes nothing and writes no audit row.
4. **Admin cancel reuses `SubscriptionService.cancel`** with the account as caller, so the rule is
   the user's own (section 7.3); `AdminSubscriptionService` adds the audit row (the user's own
   cancel is not audited today).
5. **The future-expiry check uses the injected `Clock`** in the service (400 "The override must
   expire in the future"), not `@Future`, so tests and the demo clock agree.
6. **`PUT /api/v1/admin/accounts/{id}/subscription` is an explicit 405 handler** with a message, as
   run 20 did for deleting a game.
7. **The override form takes a game id** (shown in the game's admin page address), not a picker:
   the simplest form that works without JavaScript.
8. **Expiry boundary (run 19 review item 8):** the flow check proves the UTC round trip (the expiry
   typed, 2031-06-15T12:30, is shown back unchanged after a database read) and that an override
   lets a user without a plan play. The exact `expires_at > now` boundary stays covered by unit
   tests only: proving it live would make the flow check wait for a real expiry.
9. **The page controller has no own role check:** `AdminInterceptor` (run 20) covers `/admin/**`.
10. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 6
    of 27 before the code).
11. **After the review:** the account page treats only "cannot be reached" (`ResourceAccessException`,
    5xx) as unavailable; the override form asks Auth for the account first (an unknown id is the 404
    page); unlocking an account with nothing to clear writes no row (like the region); Auth answers a
    concurrent change of one account with 409. Subscription's API itself still does not check that
    the user or game exists (rule E-1): recorded in KNOWN_LIMITATIONS.
12. **"A later token carries the new region" (AC-1)** rests on `AuthService.refresh` and sign-in
    building the token from the stored user (`TokenService.createToken(user)`, covered by
    `TokenServiceTest`); the run 21 tests prove the stored region changes.
