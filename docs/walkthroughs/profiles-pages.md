# Walkthrough: profile pages (run 10)

SPEC-R2 8.2, 8.4; D-90. All in `web-frontend`.

## Sign-in with two profiles, then "Who's playing?"
| Step | File · method | What happens |
|---|---|---|
| 1 | `AccountPageController.login` | Auth's login → both cookies written. `AuthClient.me` → `profileCount` 2 or more → `redirect:/profiles`; otherwise `/` (the token already carries the only profile). |
| 2 | `ProfilePageController.profiles` | Account id from `me`; `AuthClient.listProfiles`; template `profiles.html`: one POST form per profile with the avatar circle (CSS class `avatar-N`, initial from `ProfileInfo.initial()`) and the name. |
| 3 | `ProfilePageController.selectProfile` | Needs `gf_token` and `gf_refresh`. `AuthClient.selectProfile` sends the refresh token; Auth stores the choice on it and returns a new access token with `profileId`; `TokenCookie.writeAccess` replaces only `gf_token`; `redirect:/`. |
| 4 | `ServiceErrorHandler.currentProfile` → `ProfileCheck.selectedProfile` | On every signed-in GET page: `me` gives `selectedProfileId`, the list gives its name and avatar; `fragments.html` shows them with "Switch profile". Any Auth error → nothing shown. |

## Managing profiles (`/account/profiles`)
`accountProfiles` lists each profile with a rename/avatar form (posts to
`/account/profiles/{id}` → `updateProfile`) and a create form (`createProfile`). Auth's 400/409
messages ("An account can have up to five profiles") come back as `createError`/`editError` and
are shown under the field (`is-invalid`, `aria-describedby`). "Delete" opens
`profile-delete.html` ("This also deletes Kid's favorites and play history."), whose POST calls
`deleteProfile`; "You cannot delete your last profile" is shown as `deleteError`.

## Pages that need a profile
`ProfileCheck.hasSelectedProfile(token)`: a page calls it and returns `redirect:/profiles` when it
is false (used by favorites, history and play from runs 13, 14 and 18).

Tests: `ProfilePagesTest`, `ProfilePagesWebTest`, `ProfileCheckTest`; `flow-check.sh`
`check_profiles`.
