# Plan: 10-profiles-pages

| Step | What | Files |
|---|---|---|
| 1 | DTOs `ProfileInfo`, `SelectedProfileToken`; `UserProfile` + 2 fields; `AuthClient` profile calls; `TokenCookie.writeAccess`. | web dto, AuthClient, TokenCookie |
| 2 | `ProfileCheck`; `ServiceErrorHandler` `currentProfile`; login redirect to `/profiles` with 2+ profiles. | web |
| 3 | `ProfilePageController`; templates `profiles`, `account-profiles`, `profile-delete`; nav and avatar CSS in `fragments.html`. | web |
| 4 | `flow-check.sh` `check_profiles`; records. | scripts, records |
