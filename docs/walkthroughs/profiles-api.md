# Walkthrough: profiles (run 09)

SPEC-R2 4.4; REQ-ACC-032 to 037, 039, 040; D-89. All in `auth-service`.

## Creating a profile: `POST /api/v1/accounts/12/profiles {"name":"Kid","avatarId":"avatar-3"}`
| Step | File · method | What happens |
|---|---|---|
| 1 | `SecurityConfig` | The token must be USER or ADMIN (SERVICE gets 403). |
| 2 | `ProfileController.create` | Takes the account id from the path and the caller's id (`sub`). |
| 3 | `ProfileService.create` | Caller ≠ account → 403 "This account belongs to another user". Name trimmed, 1–30 chars; avatar one of eight; else 400. |
| 4 | `UserRepository.findByIdForUpdate` | Locks the account row until the transaction ends, so two parallel creates take turns. |
| 5 | `ProfileRepository.countByUserId` | Five already → 409 "An account can have up to five profiles". |
| 6 | `ProfileRepository.save` | 201 `{"profileId","name","avatarId"}`. |

## Deleting: `DELETE .../profiles/41`
Same checks; locks the account; the profile must belong to it (else 404); the last one → 409
"You cannot delete your last profile". `RefreshTokenService.clearSelectedProfile` removes it from
sign-ins that had selected it; the row is deleted; `PROFILE_DELETED` is audited. (Asking Catalog
to delete the profile's favorites and history comes in run 14.)

## Login and selecting
| Step | File · method | What happens |
|---|---|---|
| 1 | `AuthService.login` | After the password check, `ProfileService.singleProfileId`: exactly one profile → `TokenService.createToken(user, null, id)`, so the access token has `profileId` and the refresh token remembers it. |
| 2 | `ProfileController.select` → `ProfileService.select` | Checks the account and the profile, then `RefreshTokenService.selectProfile`: the refresh token must be this account's, unused, unrevoked, unexpired (else 401); stores the profile on it. |
| 3 | `TokenService.createAccessToken` | A new access token with `profileId`; 200 `{"token","expiresIn"}`. |
| 4 | later `POST /api/v1/auth/refresh` | `AuthService.refresh` copies the stored profile into the new tokens, so the choice survives. |

`GET /api/users/me` (`UserController.me`) adds `selectedProfileId` (from the token) and
`profileCount`. Registration (both contracts, `AuthService.register`/`legacyRegister`) and
`DataSeeder` create the first profile, named after the username, with `avatar-1`; V8 did the same
for every existing account. Tests: `ProfileServiceTest`, `ProfileApiTests`.
