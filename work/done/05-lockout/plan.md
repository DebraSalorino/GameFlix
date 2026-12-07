# Plan: 05-lockout

| Step | What | Files |
|---|---|---|
| 1 | `V3__lockout.sql` (three columns); `User` fields, getters and three small state methods (`recordFailure`, `lock`, `clearFailures`). | migration, `User.java` |
| 2 | `AuthService`: constructor with `AuditService`, `Clock`, three lockout settings; one private `checkPassword(User, password)` used by `login` and `legacyLogin` that applies rules 2 to 5 and saves the user; properties with comments. | `AuthService.java`, `application.properties` |
| 3 | Quick verify (LockoutTest, AuthServiceTest, AuthApiTests). Regenerate `schema.sql`. | `schema.sql` |
| 4 | Full verify, acceptance, review, records (walkthrough, VERIFICATION, KNOWN_LIMITATIONS: lockout built, admin unlock in run 21; CHANGELOG; STATUS). | records |
