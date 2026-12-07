# Assumptions: 18-sessions-and-heartbeat

1. **No `SessionService` class**: the SPEC names `SessionService.closeStale`, but every session rule
   has lived in `EntitlementService` since release 1, so `heartbeat`, `closeStale` and
   `endAllSessions` go there (fewest classes). (D-98)
2. **Conditions 1 to 4 are one shared private method** (`checkConditionsOneToFour`), so starting and
   each heartbeat apply exactly the same rule (E-3); only starting checks the session limit.
3. **Play needs a profile through Subscription's own 409** "Choose a profile first": the play page
   redirects to `/profiles` on that answer, so no extra Auth call is made. (D-98)
4. **The heartbeat goes through the frontend** (`POST /play/sessions/{id}/heartbeat`), which passes
   Subscription's status and JSON body through; a 401 becomes `{"message":"Please sign in again"}`
   and the script stops, so it never follows a redirect to the login page. (D-98)
5. **The device text is derived on the server** from the User-Agent ("Chrome on macOS"), never sent
   by the script.
6. **A failed play-history call is logged** (session id and exception class) and the 201 stands.
7. **Old sessions** (before V6) have no profile or device; the account table shows "—".
8. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   1 of 6 before the code).
