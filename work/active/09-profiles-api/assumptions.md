# Assumptions: 09-profiles-api

1. **Test-first order was not kept strictly.** The production code was written while the
   acceptance-test subagent worked, so its unit and integration tests compiled and passed at once;
   only the live checks in `acceptance.sh` were seen failing first (against the old stack). The
   tests were still written from `spec.md` alone. (Logged honestly; no test was fitted to code.)
2. **Profile deletion does not yet ask Catalog** to delete favorites and history (SPEC-R2 4.4);
   `idea.md` puts that call in run 14, so the 503 case is not built here.
3. **Name and avatar rules are checked in `ProfileService`**, not with bean validation, because
   "1 to 30 characters after trimming" needs the trim first; every refusal is `{"message"}`. (D-89)
4. **"At most five" and "not the last" lock the account row** (`SELECT ... FOR UPDATE`) inside the
   transaction, so parallel requests cannot make six or zero profiles. (D-89)
5. **Deleting a profile clears it from refresh tokens that selected it**, so a refresh never
   issues a token for a profile that no longer exists. (D-89)
6. **`select` refuses a used, revoked, expired or other account's refresh token with 401**
   "Please sign in again", the same message as refresh. (D-89)
7. **`ProfileService.countProfiles`** was added beyond the contract, for `GET /api/users/me`.
8. **Registration (both contracts) and the account's first profile are one transaction**
   (`@Transactional` on `register`/`legacyRegister`); the seeded administrator also gets a profile.
9. **Fixtures:** three unit tests construct `AuthService` with a mocked `ProfileService` whose
   `singleProfileId` returns null (Mockito's default for `Long` is 0); `AuthApiTests` deletes
   profiles before users; `findUserById(999L)` became `findUserById(999L, null)`. No assertion changed.
