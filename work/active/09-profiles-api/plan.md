# Plan: 09-profiles-api

| Step | What | Files |
|---|---|---|
| 1 | V8 migration; `Profile`, `ProfileRepository`; `UserRepository.findByIdForUpdate`. | auth: migration, 2 new classes |
| 2 | `ProfileService`, `ProfileException`, `ProfileController`, four DTOs; handler. | auth |
| 3 | `TokenService` `profileId` claim + `createAccessToken`; `RefreshTokenService.selectProfile`/`clearSelectedProfile`; `RefreshToken` selected profile updatable. | auth |
| 4 | `AuthService` (default profile on both registrations, single profile at login, `findUserById(id, profileId)`), `UserResponse`, `UserController.me`, `DataSeeder`. | auth |
| 5 | Records, schema.sql, walkthrough. | records |
