# Profiles API

## Goal
Give each account up to five profiles and put the selected one in the token (REQ-ACC-032 to
037, 039, 040). SPEC-R2 section 4.4.

## Who it is for
Households sharing one account; later runs that key favorites, history and sessions by profile.

## Behavior
For account 12 (`debra_s`):
- Registration (both contracts) creates one profile named `debra_s` with `avatar-1`. The
  migration creates one for every existing user.
- `GET /api/v1/accounts/12/profiles` → `[{"profileId":40,"name":"debra_s","avatarId":"avatar-1"}]`.
- `POST /api/v1/accounts/12/profiles` `{"name":"Kid","avatarId":"avatar-3"}` → 201. A sixth →
  409 `{"message":"An account can have up to five profiles"}`. `avatarId` `avatar-99` → 400.
- `PUT .../profiles/41` `{"name":"Kiddo","avatarId":"avatar-3"}` → 200; nothing is deleted.
- `DELETE .../profiles/41` → 204. Deleting the only profile → 409
  `{"message":"You cannot delete your last profile"}`. Audit row `PROFILE_DELETED`.
- Another account's token on `/accounts/12/...` → 403
  `{"message":"This account belongs to another user"}`; an ADMIN token may GET.
- Login: the access token carries `profileId` when the account has exactly one profile; with
  two or more it carries none.
- `POST .../profiles/41/select` `{"refreshToken":"B"}` → 200 `{"token","expiresIn"}`; the new
  token has `profileId: 41`, and a later refresh with B's successor keeps it.
- `GET /api/users/me` adds `selectedProfileId` and `profileCount`.

## Out of scope
Pages (run 10). Deleting the profile's favorites and history in Catalog (run 14 wires that
call in). Avatar image files.

## Constraints
Table `profile`; `refresh_token.selected_profile_id`. Names are 1 to 30 characters after
trimming. Avatars are the ids `avatar-1` to `avatar-8`. The legacy endpoints keep their exact
bodies.

## Depends on
03-audit-and-correlation, 04-key-ids-and-service-token, 06-refresh-tokens.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests: sixth profile refused; last profile cannot be deleted; rename keeps the id.
3. Tests prove the login token has `profileId` with one profile and none with two.
4. A test proves `select` then `refresh` yields a token with the same `profileId`.
5. An integration test proves 403 on another account's profiles.
6. The four legacy-endpoint tests still pass byte for byte.
