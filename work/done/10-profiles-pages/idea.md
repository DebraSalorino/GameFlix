# Profile pages

## Goal
Let users pick and manage profiles in the browser. SPEC-R2 sections 8.2 and 8.4.

## Who it is for
Signed-in users.

## Behavior
- After login with two or more profiles, the user lands on `GET /profiles` ("Who's playing?")
  showing each profile as a coloured circle with its initial and its name. Choosing one posts
  to `/profiles/{id}/select`, which calls Auth with the `gf_refresh` cookie's token, sets the
  new `gf_token`, and goes to `/`.
- With exactly one profile, login goes straight to `/`.
- `GET /account/profiles`: create (name, avatar), rename, change avatar, delete. Delete has a
  confirmation step that says "This also deletes Kid's favorites and play history."
- The navigation shows the selected profile's name and avatar and a "Switch profile" link.
- Errors show the service's message next to the form: the sixth profile, the last profile.
- A page that needs a profile and finds `selectedProfileId` null redirects to `/profiles`.
  (No such page exists yet; add the check as one reusable method and test it.)

## Out of scope
Favorites and history pages. Image uploads.

## Constraints
No JavaScript. Avatars are CSS only: eight fixed colours for `avatar-1` to `avatar-8`.
Landmarks, labels and field-level errors as on existing pages. `AuthClient` gains the profile
calls; `/api/users/me` already returns `selectedProfileId`.

## Depends on
09-profiles-api.

## Done when
1. `scripts/verify.sh` passes.
2. Controller tests: two profiles → redirect to `/profiles`; one profile → redirect to `/`;
   select sets a new `gf_token` cookie.
3. A controller test proves the 409 message for a sixth profile is rendered on the page.
4. A test proves the "needs a profile" check redirects to `/profiles` when none is selected.
5. `flow-check.sh` gains: create a second profile, see the picker after sign-in, select it,
   delete it again.
