# Assumptions: 13-favorites

1. **No foreign key to profiles or users**: they live in Auth's schema; `favorite` keeps
   `profile_id` and `user_id` from the signed token, and every query also filters on `user_id`.
   (D-92)
2. **The catalog pages ask Catalog for the favorites** when signed in (one extra call) to know
   which button to show; a 409 means no profile is selected, so no buttons. (D-92)
3. **The forms carry `returnTo`** (the page's own path and query) and the controller only follows
   a local path (`/...`, not `//` or a backslash); otherwise it goes to `/favorites`. (D-92)
4. **A favorite of a deleted profile stays in the table** until run 14 adds the library delete.
5. **POST add/remove do not call `ProfileCheck`**: Catalog's 409 already says "no profile", which
   sends the user to `/profiles`.
6. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   1 of 5 before the code).
