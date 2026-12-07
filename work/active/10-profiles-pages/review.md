# Review: 10-profiles-pages

Independent review of `git diff main...HEAD` (branch `run/10-profiles-pages`) against `spec.md`
(contract, AC-1..AC-6), `idea.md`, `assumptions.md`, SPEC-R2 8.2/8.4, D-90, `docs/architecture.md`
and `docs/conventions.md`.

Checks run: `work/active/10-profiles-pages/acceptance.sh` (14 passed, 0 failed, 0 skipped);
`web-frontend ./mvnw -q -B test` (exit 0; ProfilePagesTest 18, ProfilePagesWebTest 6, ProfileCheckTest 7);
7 live requests against http://localhost:8081 with a throwaway user (register, login, create
"Kid", update an unknown profile id, login again, picker, select with only `gf_refresh`).

Verdict: one blocker, four should-fix, the rest nits.

## Findings

### 1. Blocker: selecting a profile when the access cookie has just expired signs the user out
`ProfilePageController.java:76-84`, `TokenCookie.java:68-70`, `RefreshInterceptor.java:60-62`.
When `gf_token` has expired (Max-Age 840) but `gf_refresh` is still there, `RefreshInterceptor`
refreshes first. That rotates the refresh token, so Auth marks the old one used. The interceptor
calls `useForThisRequest` only for the access token. `selectProfile` then reads
`tokenCookie.readRefresh(request)`, which is still the old, now-used cookie value, and sends it to
`/select`. Auth's `RefreshTokenService.selectProfile` rejects a used token with 401, and
`ServiceErrorHandler.handleUnauthorized` clears both cookies.
**Reproduced live:** POST `/profiles/{kid}/select` with only `gf_refresh` gave four Set-Cookie
headers (the new pair, then both cleared) and `Location: /login?expired`.
Why it matters: someone who leaves "Who's playing?" open for 14 minutes and then picks a profile
is signed out with "session expired", even though their 7-day sign-in is valid. Even if Auth did
not reject the old token, the choice would be stored on a token the browser no longer holds, so
the next refresh would drop the profile. Fix: have `useForThisRequest` (or a sibling method) also
keep the new refresh token for the request, and have `readRefresh` check that attribute first, as
`read` does. Add a web test that sends only `gf_refresh` to the select endpoint.

### 2. Should-fix: an update refused with 404 shows no message at all
`ProfilePageController.java:152-156`, `account-profiles.html:20,30-33`.
A 404 from `updateProfile` sets `editError` and `editProfileId` to the requested id. The template
shows the error only inside the section whose `profile.profileId` matches. On a 404 that profile
is by definition not in the list (deleted in another tab, or a foreign or typed id), so the
message is never rendered.
**Reproduced live:** POST `/account/profiles/999999` returned 200 with the plain list and no
"Profile not found" anywhere.
Why it matters: the user gets no feedback (SPEC-R2 8.4 field-level errors). The spec's contract
literally asks for "editError and editProfileId" on 404, so the contract has the gap too. Fix:
redirect to `/account/profiles` with a page-level notice on 404 (as `deleteConfirmation` does),
or render `editError` at the top when no section matches.

### 3. Should-fix: deleting the profile in use leaves a stale `profileId`, and `hasSelectedProfile` says true
`ProfilePageController.java:189-204`, `ProfileCheck.java:63-66`.
Auth clears the deleted profile from the refresh tokens, but the current `gf_token` keeps the
`profileId` claim for up to 14 minutes. `/api/users/me` takes `selectedProfileId` straight from
that claim (`auth UserController.java:52-59`). So after the user deletes the profile they are
using:
- `ProfileCheck.hasSelectedProfile` returns **true** for a profile that no longer exists. This is
  the reusable SPEC-R2 8.4 check that runs 13, 14 and 18 are meant to use for favorites, history
  and play.
- The navigation quietly drops the avatar and the "Switch profile" link, and the user is not sent
  to the picker.

Fix: in `deleteProfile`, when `me.selectedProfileId()` equals the deleted id, redirect to
`/profiles`, or get a fresh access token. Alternatively, make `hasSelectedProfile` confirm the id
is in `listProfiles`. Either way, add a test.

### 4. Should-fix: after an edit error, the edit form shows the old name instead of what was typed
`account-profiles.html:28-29,38-39`, `ProfilePageController.java:152-156`.
On a 400 the edit form refills `name` from `profile.name` and the avatar from `profile.avatarId`,
so the message "A profile name must be 1 to 30 characters" appears under the old, valid name. The
create form keeps the typed value (`th:value="${name}"`); the edit form does not. In addition, a
400 about the avatar ("Choose one of the avatars ...") is wired to the name field
(`aria-describedby` and `is-invalid` on the name input), not to the avatar fieldset.
Why it matters: SPEC-R2 8.4 asks for field-level errors. As it stands, the error points at the
wrong value or the wrong field. Fix: put the submitted `name` and `avatarId` back into the model
and use them for the section being edited.

### 5. Should-fix: screen readers announce the avatar radio buttons as "avatar-1" ... "avatar-8"
`account-profiles.html:41-42,70-71`.
The only accessible name is the visually hidden internal id, so a screen-reader user hears
"avatar-3, radio button, 3 of 8", while a sighted user sees a red circle. The name says nothing
about what is being chosen (WCAG 2.4.6, labels describe purpose), and there is no way to tell
which avatar is which. To answer the question in the brief: the radios are technically labelled
and grouped (fieldset and legend "Avatar" are present and correct), but the "avatar-N" text is
not an acceptable label for a page Debra has to defend on accessibility. Fix: map each id to a
colour name (Blue, Green, Red, Purple, Orange, Teal, Pink, Grey) and use that as the hidden label,
or as a visible one.

### 6. Nit: the navigation lookup costs more than TD-19 says, and Auth latency now affects every page
`ServiceErrorHandler.java:69-76`, `docs/TECH_DEBT.md` TD-19.
`currentProfile` runs for every GET handler, including:
- GETs that only redirect (`/account/profiles/{id}/delete` with an unknown id);
- `GET /login` and `/register` when a stale cookie is present;
- Spring's `/error` dispatch (`RefreshInterceptor` excludes `/error`, this does not).

On `/profiles` and `/account/profiles` the controller repeats `me` and `listProfiles`, so those
pages make 4 Auth calls, not "two extra". The catalog pages did not call Auth before. When Auth is
slow, each now waits for the `me` timeout (2 s connect, 5 s read) before rendering.
There is no correctness problem: a 401 is swallowed only for the navigation, and the page's own
calls still send it to `handleUnauthorized`. The POST skip is correct. Update TD-19 to state the
real cost, including the latency coupling.

### 7. Nit: with no profile selected, there is no link to the picker
`fragments.html` (nav), `account-profiles.html`.
"Switch profile" appears only when a profile is selected, and `/account/profiles` has no link to
`/profiles`. A user with 2+ profiles who leaves the picker without choosing can get back only by
typing the URL or signing in again. Consider a "Choose profile" link when signed in with no
selection.

### 8. Nit: spec deviation, error handlers do not set `currentProfile`
`ServiceErrorHandler.java:101-163`.
The contract says the 429 and other exception handlers "also put currentProfile (null is fine)".
They do not. The template's null check makes this harmless, but it is an undocumented gap
between spec and code. Either add `model.addAttribute("currentProfile", null)` or note the
deviation in `assumptions.md`.

### 9. Nit: AC-3's last-profile message is not checked in the rendered page
`ProfilePagesTest.delete_lastProfile_showsServiceMessage` checks only the model attribute. No web
test renders `deleteError`. AC-3 says both 409 messages "appear on the page", and only the
sixth-profile one is proven in HTML.

### 10. Nit: smaller robustness gaps on the login and account-id paths
- `AccountPageController.java:133-138`: if the extra `me` call fails (5xx or timeout) after both
  cookies are written, the user sees "GameFlix cannot reach one of its services" although they are
  signed in.
- `ProfilePageController.java:213-216`: `accountId` dereferences `me` without a null check
  (`ProfileCheck` does check it). A null body gives an NPE and a 500 page instead of the
  service-error page.

### 11. Nit: flow-check `check_profiles`
`scripts/flow-check.sh:347-381`.
- The new function was inserted between the comment "# 0. Look up the seeded games by title ..."
  and `check_seed_lookup`, so that comment now sits above the wrong function.
- The password `flowcheck-new-pass` is copied from `check_password_change` instead of shared
  through a variable, so the two will drift.
- "navigation shows the selected profile" searches the whole page text of `/` for "Kid", not the
  header. There is no false PASS today (no seed text contains "Kid", and "Switch profile" only
  appears with a selection), but scoping the check to `<header>` would make it exact.
- An empty `kid_id` correctly makes the later checks FAIL.

### 12. Nit: wrong test count in the records
`docs/VERIFICATION.md` lists `ProfilePagesTest` (19). Surefire runs 18.

### 13. Nit: repeated controls have no profile context
`account-profiles.html:27,46-47`. Each profile section has a "Name" label, a "Save" button and a
"Delete" link with identical text. Section headings give some context, but a screen reader's list
of form fields or links reads "Name, Name, Name" and "Delete, Delete". Consider visually hidden
suffixes ("Save Kid", "Delete Kid").

## Checked and found sound
- **Account id source and cross-account access:** the account id always comes from `me(token)`;
  Auth enforces own-account (403) and `findByIdAndUserId` (404). A foreign `profileId` cannot be
  acted on. It gives the error page on select and delete, and nothing visible on update
  (finding 2).
- **Missing cookies:** every handler redirects to `/login` without `gf_token`, and select also
  without `gf_refresh`.
- **401 handling:** the controller catches only 400, 409 and 404. A 401 always reaches
  `handleUnauthorized`. `ProfileCheck` swallows a 401 only for the navigation.
- **CSRF (D-49):** `writeAccess` uses the shared `addCookie` (HttpOnly, SameSite=Strict, Path=/,
  Max-Age 840, no Secure), the same as the existing cookies. All state changes are POST forms.
- **Templates:** HTML is valid. Ids are unique across repeated forms (`name-{id}`,
  `edit-error-{id}`, `avatar-N-{id}`, `new-avatar-N`). Each radio group has a fieldset and legend.
  `is-invalid` and `aria-describedby` are wired on both name fields. Every page has header, main
  and footer landmarks. There is no `<script>`, and all output uses `th:text` (escaped).
- **Avatar contrast with white text:** every colour passes 4.5:1. #1d4ed8 6.7, #047857 5.48,
  #b91c1c 6.47, #7e22ce 6.98, #c2410c 5.18, #0f766e 5.47, #be185d 6.04, #374151 10.31.
- **Fixture changes:** `ServiceErrorHandlerTest`, `RefreshFlowWebTest` and `RateLimitWebTest`
  only add `ProfileCheck` to the constructor or `@Import`. No assertion was removed or weakened.
- **Login redirect:** AC-1 holds, confirmed live (one profile → `/`, two → `/profiles`).
- **Records:** the walkthrough, CHANGELOG, D-90 ("Pending review") and TD-19 are present and
  accurate, apart from findings 6 and 12.

## Resolution (by the builder, after the review)
1. Fixed (blocker): `RefreshInterceptor` also keeps the new refresh token for the request
   (`TokenCookie.useRefreshForThisRequest`; `readRefresh` checks it first). Test
   `select_afterAutomaticRefresh_sendsTheNewRefreshToken`.
2. Fixed: a 404 on update redirects to `/account/profiles?notFound` with a notice. Test
   `update_unknownProfile_redirectsWithNotice`.
3. Fixed for this device: deleting the profile in use redirects to `/profiles`. Test
   `delete_profileInUse_goesToThePicker`. A deletion on another device stays stale up to 15
   minutes (KNOWN_LIMITATIONS); `hasSelectedProfile` keeps its one-call contract.
4. Fixed: the edit form refills what was typed; one error area per form, referenced by both the
   name field and the avatar fieldset (same for the create form).
5. Fixed: avatars are announced by colour name (Blue … Grey).
6. Fixed: TD-19 states the real cost and the latency coupling.
7. Fixed: "Choose who's playing" link on `/account/profiles`.
8. Kept and recorded (assumptions item 8).
9. Fixed: `deleteLastProfile_rendersTheMessage`.
10. Fixed: the login lookup failing still goes home; a null `me` is treated as 401.
11. Fixed: the comment is back above `check_seed_lookup`; the navigation check reads only the
    `<header>`. The password literal is still repeated in `check_profiles` (commented).
12. Fixed: counts in VERIFICATION.
13. Fixed: "Save" and "Delete" carry the profile name for screen readers.
    `check_profiles` (added in this run) now expects the picker after deleting the profile in use.
