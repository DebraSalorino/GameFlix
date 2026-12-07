# Assumptions: 14-play-history

1. **Recording a play needs an existing game**, visible or not (a session may have started just
   before a license ended); an unknown id → 404. (D-93)
2. **Repeated plays update the row read-then-save**; two repeat plays of the same game by the
   same profile at the same instant could count once. Two simultaneous *first* plays would hit the
   primary key: the second is caught and counted as a repeat (run 14 review). Subscription records one play per session start
   (run 18), so this is rare. (D-93; TECH_DEBT)
3. **Popular** counts never-played games as 0 and breaks ties by newest release, then id; hidden
   games are never shown. (D-93)
4. **Auth's profile delete holds the account lock while it calls Catalog** (at most 2 s + 5 s).
   If Catalog succeeds but the database delete then fails, the library is gone and the profile
   stays; deleting again finishes the job. (D-93)
5. **Correlation headers**: Auth's `CatalogClient` reads the id and source address that
   `CorrelationIdFilter` stored on the current request (via `RequestContextHolder`); the two header
   name constants became public for that.
6. **Popular is an extra**: if the call fails the no-results page shows without it.
7. **Fixtures**: existing `GameController` slice tests mock `PlayHistoryService`; `ProfileServiceTest`
   and `ProfileApiTests` pass a token to `delete` and mock `CatalogClient`. No assertion changed.
8. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   2 of 8 before the code). A database-level test of the scoped delete was not written (Catalog
   has no DB test setup); the service test checks the user id passed, and the JPQL filters on it.
