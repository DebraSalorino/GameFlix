# Assumptions: 10-profiles-pages

1. **The navigation's profile comes from two Auth calls per page** (`/api/users/me` and the
   profile list), made only for GET requests and only when signed in; any failure just hides it.
   The frontend never decodes tokens itself (E-8). Cost recorded as TD-19. (D-90)
2. **Login asks `/api/users/me` once more** to decide between `/profiles` and `/`. (D-90)
3. **Selecting replaces only `gf_token`**; the refresh cookie stays (Auth stored the choice on it).
4. **The delete confirmation is a separate page** (`GET /account/profiles/{id}/delete`), found in the
   account's own list; an id not in the list returns to the list.
5. **"Favorites" and "History" links are not in the navigation yet**: those pages come in runs 13
   and 14 (idea's "Out of scope").
6. **Fixtures:** `ServiceErrorHandlerTest` builds the handler with a mocked `ProfileCheck`;
   `RefreshFlowWebTest` and `RateLimitWebTest` import `ProfileCheck`. No assertion changed.
7. **The run's tests were written before the code and seen failing** (compile errors only on the
   contract's missing classes; acceptance 1 of 8).
8. **Error handlers do not add `currentProfile`** (the spec said they "also put" it, null being
   fine): the template's null check gives the same result, so the navigation simply shows no
   profile on error pages. (Review finding 8.)
