# Spec: 09-profiles-api

SPEC-R2 4.4 (and 3.4 `profileId` claim); REQ-ACC-032 to 037, 039, 040. Every criterion traces to
`idea.md`. All in `auth-service`, package `com.gameflix.auth` (DTOs in `.dto`).

## Contract (names the tests use)

| Type | Shape |
|---|---|
| Migration `V8__profile.sql` | Table `profile`: `id` BIGINT AUTO_INCREMENT PK, `user_id` BIGINT NOT NULL (FK `users.id`, index), `name` VARCHAR(30) NOT NULL, `avatar_id` VARCHAR(20) NOT NULL, `created_at` DATETIME(6) NOT NULL. Inserts one profile (`LEFT(username, 30)`, `avatar-1`) for every existing user. (`refresh_token.selected_profile_id` exists since V5.) |
| `Profile` (`@Entity`, table `profile`) | `Profile(Long userId, String name, String avatarId, Instant createdAt)`; getters `getId`, `getUserId`, `getName`, `getAvatarId`, `getCreatedAt`; `void update(String name, String avatarId)`. |
| `ProfileRepository extends JpaRepository<Profile, Long>` | `List<Profile> findByUserIdOrderByIdAsc(Long userId)`, `long countByUserId(Long userId)`, `Optional<Profile> findByIdAndUserId(Long id, Long userId)`. |
| `UserRepository` | adds `Optional<User> findByIdForUpdate(Long id)` (`@Lock(PESSIMISTIC_WRITE)`, JPQL), used to make "at most five" and "not the last" safe under parallel requests. |
| `ProfileException extends RuntimeException` | `ProfileException(HttpStatus status, String message)`, `HttpStatus getStatus()`. `GlobalExceptionHandler` maps it to that status with `{"message": ...}`. |
| dto records | `ProfileRequest(String name, String avatarId)`; `ProfileResponse(Long profileId, String name, String avatarId)` with `static from(Profile)`; `SelectProfileRequest(String refreshToken)`; `SelectProfileResponse(String token, long expiresIn)`. |
| `ProfileService` (`@Service`) | Constructor `ProfileService(ProfileRepository profileRepository, UserRepository userRepository, RefreshTokenService refreshTokenService, TokenService tokenService, AuditService auditService, Clock clock)`. Constants `MAX_PROFILES = 5`, `DEFAULT_AVATAR = "avatar-1"`. Methods: `Profile createDefault(User user)`; `Long singleProfileId(Long userId)` (the id when the account has exactly one profile, else null); `List<ProfileResponse> list(Long accountId, Long callerId, String callerRole)`; `ProfileResponse create(Long accountId, Long callerId, ProfileRequest request)`; `ProfileResponse update(Long accountId, Long callerId, Long profileId, ProfileRequest request)`; `void delete(Long accountId, Long callerId, String callerRole, Long profileId)`; `SelectProfileResponse select(Long accountId, Long callerId, Long profileId, String refreshToken)`. |
| Rules in `ProfileService` | caller ≠ account → 403 "This account belongs to another user" (ADMIN may `list` any account). Name trimmed, 1–30 chars, else 400 "A profile name must be 1 to 30 characters". Avatar not `avatar-1`…`avatar-8` → 400 "Choose one of the avatars avatar-1 to avatar-8". Sixth → 409 "An account can have up to five profiles". Unknown profile or another account's → 404 "Profile not found". Deleting the only one → 409 "You cannot delete your last profile". Delete audits `PROFILE_DELETED` (resource `PROFILE`, before `{"name"}`), and clears the profile from refresh tokens that selected it. |
| `RefreshTokenService` | adds `void selectProfile(String rawRefreshToken, Long userId, Long profileId)`: the token must exist, belong to `userId`, be unused, unrevoked and unexpired, else `RefreshRejectedException` (401 "Please sign in again"); stores `profileId` on it. Adds `void clearSelectedProfile(Long profileId)`. |
| `TokenService` | access tokens carry claim `profileId` (number) when `selectedProfileId` is not null. Adds `String createAccessToken(User user, Long profileId)` and `long getTtlSeconds()`. Constructor unchanged. |
| `AuthService` | constructor gains `ProfileService profileService` right after `AuditService`. `register` and `legacyRegister` call `profileService.createDefault`. `login`: when `singleProfileId` is not null → `tokenService.createToken(user, null, id)`, else `tokenService.createToken(user)` as before. `findUserById(Long userId, Long selectedProfileId)` replaces `findUserById(Long)`. |
| `UserResponse` | adds `Long selectedProfileId` and `long profileCount` after `marketingConsent`; `from(User user, Long selectedProfileId, long profileCount)`. Register answers `selectedProfileId` null, `profileCount` 1. |
| `UserController.me` | passes the token's `profileId` claim (null when absent). |
| `ProfileController` `/api/v1/accounts/{accountId}/profiles` | GET → 200 list; POST → 201; PUT `/{profileId}` → 200; DELETE `/{profileId}` → 204; POST `/{profileId}/select` → 200. Caller = token `sub` and `role`. |
| `DataSeeder` | the administrator it creates also gets a default profile. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Registration (both contracts) creates one profile named after the username with `avatar-1`; V8 gives every existing user one. | Behavior 1 |
| AC-2 | GET lists the account's profiles; POST creates (201); the sixth → 409; `avatar-99` → 400; a 31-character or blank name → 400. | Behavior 2–3; Done 2 |
| AC-3 | PUT renames and changes avatar, keeping the id. | Behavior 4; Done 2 |
| AC-4 | DELETE → 204 with a `PROFILE_DELETED` audit row; deleting the last → 409. | Behavior 5; Done 2 |
| AC-5 | Another account's token → 403 with the message; ADMIN may GET; ADMIN may not POST. | Behavior 6; Done 5 |
| AC-6 | Login token has `profileId` with one profile, none with two. | Behavior 7; Done 3 |
| AC-7 | `select` → 200 `{"token","expiresIn"}` with `profileId`; refreshing that refresh token keeps it; a used or foreign refresh token → 401. | Behavior 8; Done 4 |
| AC-8 | `GET /api/users/me` has `selectedProfileId` and `profileCount`. | Behavior 9 |
| AC-9 | Legacy `/register` and `/login` bodies unchanged; `scripts/verify.sh` passes. | Constraints; Done 1, 6 |
