# Spec: 10-profiles-pages

SPEC-R2 8.2 (profile rows, navigation) and 8.4; REQ-ACC-032 to 037. Every criterion traces to
`idea.md`. All in `web-frontend`, package `com.gameflix.web` (DTOs in `.dto`).

## Contract (names the tests use)

| Type | Shape |
|---|---|
| `dto.ProfileInfo` | `record ProfileInfo(Long profileId, String name, String avatarId)` with `String initial()`: the name's first character in upper case ("?" when blank). |
| `dto.SelectedProfileToken` | `record SelectedProfileToken(String token, long expiresIn)`. |
| `dto.UserProfile` | gains `Long selectedProfileId, long profileCount` after `marketingConsent`. |
| `AuthClient` | `List<ProfileInfo> listProfiles(String token, Long accountId)` (GET `/api/v1/accounts/{id}/profiles`); `void createProfile(String token, Long accountId, String name, String avatarId)` (POST); `void updateProfile(String token, Long accountId, Long profileId, String name, String avatarId)` (PUT); `void deleteProfile(String token, Long accountId, Long profileId)` (DELETE); `SelectedProfileToken selectProfile(String token, Long accountId, Long profileId, String refreshToken)` (POST `.../{profileId}/select` with `{"refreshToken"}`). Errors are the usual `HttpClientErrorException`. |
| `TokenCookie` | adds `void writeAccess(HttpServletResponse response, String accessToken)`: sets only `gf_token` (same attributes, Max-Age 840). |
| `ProfileCheck` (`@Component`) | Constructor `ProfileCheck(AuthClient authClient)`. `ProfileInfo selectedProfile(String token)`: null when `token` is null; else `me(token)`; null when `me` is null or `selectedProfileId` is null; else the matching entry of `listProfiles(token, me.id())` (null if none). Any `RestClientException` → null (navigation never breaks a page). `boolean hasSelectedProfile(String token)`: true when `me(token)` has a non-null `selectedProfileId` (no exception caught). This is the reusable "needs a profile" check (SPEC-R2 8.4). |
| `ServiceErrorHandler` | constructor `ServiceErrorHandler(TokenCookie tokenCookie, ProfileCheck profileCheck)`; adds `@ModelAttribute("currentProfile")` → `profileCheck.selectedProfile(token)` when signed in, else null. The 429 and other exception handlers also put `currentProfile` (null is fine). |
| `AccountPageController.login` | after writing the cookies: `UserProfile me = authClient.me(accessToken)`; when `me != null && me.profileCount() >= 2` → `"redirect:/profiles"`; else `"redirect:/"`. |
| `ProfilePageController` (`@Controller`) | Constructor `ProfilePageController(AuthClient authClient, TokenCookie tokenCookie)`. No token → `"redirect:/login"` for every method. `GET /profiles` → view `profiles`, model `profiles` (list). `POST /profiles/{profileId}/select` → needs the `gf_refresh` cookie (else `"redirect:/login"`); `selectProfile(...)`; `tokenCookie.writeAccess(response, result.token())`; `"redirect:/"`. `GET /account/profiles` → view `account-profiles`, model `profiles`, `avatars` (the eight ids). `POST /account/profiles` (`name`, `avatarId`) → `"redirect:/account/profiles?created"`; on 400/409 the view `account-profiles` again with model `createError` (the service's message), `name`, `avatarId`, plus `profiles` and `avatars`. `POST /account/profiles/{profileId}` (`name`, `avatarId`) → `"redirect:/account/profiles?saved"`; on 400/404 the same view with `editError` and `editProfileId`. `GET /account/profiles/{profileId}/delete` → view `profile-delete`, model `profile` (404 page via the existing handler when unknown — throw `HttpClientErrorException.NotFound` is not needed: show `redirect:/account/profiles` when not in the list). `POST /account/profiles/{profileId}/delete` → `"redirect:/account/profiles?deleted"`; on 409 the view `account-profiles` with `deleteError`. The account id always comes from `authClient.me(token).id()`. |
| Templates | `profiles.html` ("Who's playing?", one POST form button per profile showing the avatar circle with the initial and the name); `account-profiles.html` (list with rename/avatar form per profile, a "Delete" link to the confirmation, a create form; errors under the fields with `is-invalid` + `aria-describedby`; avatar choice as labelled radio buttons); `profile-delete.html` (text "This also deletes {name}'s favorites and play history." with a POST "Delete" button and a "Cancel" link). All with header/main/footer landmarks; no JavaScript. |
| Navigation (`fragments.html`) | When `currentProfile` is set: its avatar circle and name, and a "Switch profile" link to `/profiles`; a "Profiles" link to `/account/profiles` when signed in. |
| CSS | In the shared `<head>` style: `.avatar` (round, initial centred, white text) and `.avatar-1` … `.avatar-8`, eight fixed colours each with at least 4.5:1 contrast against white. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Login with two profiles → `redirect:/profiles`; with one → `redirect:/`. | Behavior 1–2; Done 2 |
| AC-2 | `GET /profiles` lists each profile with its initial and name; select calls Auth with the `gf_refresh` value and sets a new `gf_token` cookie; no refresh cookie → login. | Behavior 1; Done 2 |
| AC-3 | `/account/profiles`: create, rename/avatar, delete with a confirmation page naming "{name}'s favorites and play history". The 409 messages for a sixth and for the last profile appear on the page. | Behavior 3, 5; Done 3 |
| AC-4 | The navigation shows the selected profile's name and avatar and "Switch profile". | Behavior 4 |
| AC-5 | `ProfileCheck.hasSelectedProfile` is false when `selectedProfileId` is null, true otherwise (a page uses it to redirect to `/profiles`). | Behavior 6; Done 4 |
| AC-6 | No JavaScript; landmarks and labels on the three new pages; `flow-check.sh` creates a second profile, sees the picker after sign-in, selects it, deletes it; `scripts/verify.sh` passes. | Constraints; Done 1, 5 |
