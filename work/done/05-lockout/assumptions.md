# Assumptions: 05-lockout

1. **Attempts during a lock are not counted** and do not extend the lock: SPEC-R2 4.2 only says
   they are refused. (D-83)
2. **The lock's audit actor is the system** (`AuditActor.system()`), because nobody is signed in
   when it happens; the locked user's id is the resource id. (D-83)
3. **"Inside 15 minutes"** is measured from the first failure of the window: a failure exactly at
   window start + 15 minutes still counts in that window; after that a new window starts.
4. **Status-based refusal** (SPEC-R2 4.2 last bullet, "an account whose status is not ACTIVE")
   needs the `status` column, which run 24 (account deletion) adds; not built here.
