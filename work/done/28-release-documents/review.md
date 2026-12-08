# Review: 28-release-documents

Independent review of `git diff main...run/28-release-documents` against `idea.md` and `spec.md`.
I spot-checked the claims against the code, `compose.yaml`, the scripts, the surefire reports and
`docs/evidence/`. `acceptance.sh` gives 123 passed, 0 failed. I did not run `scripts/verify.sh`
or any docker command (another process was running verify).

**Verdict:** no blockers. Most statements check out against the code:
- README components and diagram (`auth-service/.../CatalogClient`, `SubscriptionClient`,
  `subscription-service/.../CatalogClient`).
- Every script and its arguments (`demo-time-travel.sh`, `with-env.sh`, `verify.sh`,
  `a11y-gate.sh`, `tools/LoadCheck.java`).
- The variables table and the values `make-env.sh` writes.
- The admin paths (`AdminPageController`, `AdminAccountPageController`,
  `AdminAuditPageController`).
- The test counts. The surefire reports give 223/207/240/268 in 28/24/25/37 classes, which
  matches `docs/TEST_REPORT.md`.
- RUNBOOK: the jobs switch, the rotation startup checks (`SecurityConfig` lines 123-133) and the
  `v1.0-demo` commit `8556170`.
- The module endpoints against the controllers.
- `auth-service/README.md` changes only above the `---` line (D-61 kept).
- `docs/SPEC.md` gains only one line at the top.
- No `Human-written:` section was changed.

## Findings

1. **should-fix**: `docs/STATUS.md:6` and `:77` contradict `:56`.
   - Statement: line 6 says "release 2 (backlog runs 01 to 28) are done", and line 77 says
     "Every run 01 to 28 passed its full `scripts/verify.sh` before it was merged".
   - Evidence: the row at line 56 says run 28 is `active`, and so does `work/backlog.md:37`. Its
     evidence link `work/done/28-release-documents/result.md` does not exist yet.
     `docs/KNOWN_LIMITATIONS.md:4-5` ("all 28 backlog runs are done") has the same problem.
   - Fix: at the close step (RUN-PROTOCOL lines 24-25), set row 28 to `done` in both STATUS and
     the backlog in the same commit. Then re-run AC-4 so lines 6, 56 and 77 and
     KNOWN_LIMITATIONS agree. If the run stops before that, change lines 6 and 77 and
     KNOWN_LIMITATIONS:4-5 to "runs 01 to 27 are done; run 28 (these documents) is active".

2. **should-fix**: `docs/AI_DISCLOSURE.md:11` has a blank line inside the "Which AI tools" table.
   - Statement: the two new release 2 rows (lines 12-13) come after a blank line.
   - Evidence: in Markdown a blank line ends the table. The two rows render as a broken second
     table with no header, or as plain text.
   - Fix: delete the blank line between the "Claude Code (Anthropic), on Debra's Mac" row and the
     "…, release 2" row.

3. **should-fix**: TD-07 in `docs/TECH_DEBT.md:14` was only half updated.
   - Statement: "Cost if left" now ends with a dangling `;  `. "Why" still says "renewal is
     deferred". "How to repay" still lists "a renewal job that expires or renews rows".
   - Evidence: `subscription-service/.../LifecycleJob.java:49-63` is that job (run 16).
   - Fix:
     - Why: "Fewer moving parts."
     - Cost: "A crash between the two steps leaves no PENDING row (the user simply checks out
       again)."
     - Repay: "`@Transactional` on `checkout`."

4. **should-fix**: TD-02 in `docs/TECH_DEBT.md:9` is out of date.
   - Statement: "Repository queries and the real security filter chains of Catalog and
     Subscription are tested only by hand (curl evidence)."
   - Evidence: the security filter chains are now tested automatically. For example,
     `catalog-service/src/test/.../AdminGameControllerSecurityTest.java:59-62` uses
     `@WebMvcTest` with `@Import(SecurityConfig.class)`. The many `*SecurityTest` and
     `*PathSecurityTest` classes in `docs/TEST_REPORT.md` do the same in both services (D-37).
     Only the repository queries are untested.
   - Fix: "Repository queries of Catalog and Subscription run only against the Compose MySQL
     (curl evidence and the flow check). Their security rules are tested with `@WebMvcTest`
     plus `SecurityConfig` (D-37)."

5. **should-fix**: `README.md:84` says "Anyone else who opens an `/admin` page gets the 404
   page."
   - Evidence: `web-frontend/.../AdminInterceptor.java:41` sends a visitor who is not signed in
     to the sign-in page. Only a signed-in non-administrator gets the 404 (line 60).
     `web-frontend/README.md:32` already says this correctly.
   - Fix: "A visitor who is not signed in is sent to the sign-in page; a signed-in user who is
     not an administrator gets the 404 page."

6. **nit**: `README.md:17` says each service keeps "an append-only audit log".
   - Evidence: it is append-only in code only. The service's MySQL account can still UPDATE or
     DELETE rows (TD-11, D-73).
   - Fix: "an audit log that the code only appends to (TD-11)".

7. **nit**: the HTTPS row in `docs/KNOWN_LIMITATIONS.md:25` says "then add `Secure` to the
   `gf_token` cookie".
   - Evidence: there are two sign-in cookies since run 06: `TokenCookie.java:28`
     (`gf_token`) and `:31` (`gf_refresh`). README:165 correctly says "the sign-in cookies".
   - Fix: "add `Secure` to the `gf_token` and `gf_refresh` cookies".

8. **nit**: TD-13 in `docs/TECH_DEBT.md:20` says "Subscription's calls to Catalog (access
   rules)".
   - Evidence: since run 18 Subscription also posts play history, and that call does not forward
     the correlation id either (`subscription-service/.../CatalogClient.java:165`). The class has
     no interceptor.
   - Fix: "(access rules and play history)".

9. **nit**: "Popular on GameFlix" is shown only when a search finds nothing, but the check item
   does not say how to see it.
   - Evidence: `web-frontend/.../templates/index.html:54` shows it when
     `games.content.isEmpty()`. The CHANGELOG says this. `docs/STATUS.md:113` asks Debra to check
     it without saying how to make it appear.
   - Fix: in STATUS item 2, write "'Popular on GameFlix' (search for a word no game matches)".

10. **nit**: the renew-due row in `README.md:94` says "Moves the user's subscription period end
    to one minute ago".
    - Evidence: `scripts/demo-time-travel.sh` changes only ACTIVE or CANCELED subscriptions, and
      grace-over only GRACE ones. With any other status it exits 1 with "Nothing changed".
    - Fix: append "(ACTIVE or CANCELED)" to renew-due and "(GRACE)" to grace-over.

11. **nit**: the diff edits `DECISION_LOG.md` (D-108 to D-110), which the idea does not list.
    - Change: the status cell goes from "Proposed by Claude Code, Pending review" to "Pending
      review". No accepted entry is touched, so the "never edit after acceptance" rule holds.
    - Fix: name this change in `result.md` so it is not a silent edit.

## Checked and found true (no action)
- Variables table versus `scripts/make-env.sh` and `compose.yaml`: every `${VAR}` is in
  `.env.example` with a comment. The default `SESSION_STALE_SECONDS` of 180 for an empty value
  holds through Compose's `:-`.
- Jobs: the account-deletion job runs every 60 seconds fixed (`auth application.properties:98`).
  The lifecycle job also closes stale sessions (`LifecycleJob.java:59`). `GAMEFLIX_JOBS_ENABLED`
  is not passed by Compose, and RUNBOOK and STATUS say so.
- `demo-reset.sh` rebuilds the JARs and waits for the frontend. `demo-time-travel.sh` checks
  that the container belongs to this project and prints the rows before and after.
- Module READMEs: the endpoints match the controllers and `SecurityConfig` rules. Popular is
  limited to 4 (`PlayHistoryService.java:32`). Cookie Max-Age is 840 and 604800. Catalog has no
  `RestClient`, so "it calls no other service" holds. `ENTITLEMENT_CACHE_SECONDS` exists.
  `heartbeat.js` is the only JavaScript file.
- CI triggers, Syft, Trivy CRITICAL and the axe job match `.github/workflows/ci.yml`.
- Fresh-clone evidence: 145/145 flow checks and 31 seconds. The walkthrough index covers runs 02
  to 27, and every file exists. ADR-004 is superseded. `docs/VERIFICATION.md` covers runs 01 to
  27. The CHANGELOG has a `## 2.0.0` heading.

## Fixes (Claude Code, after the review)
1. Fixed at the close step: run 28 is set to done in `work/backlog.md` and `docs/STATUS.md` together; AC-4 re-run.
2. Fixed: the blank line in the AI_DISCLOSURE tools table removed.
3. Fixed: TD-07 rewritten (only the checkout half remains; renewal/expiry repaid by run 16).
4. Fixed: TD-02 says the security chains are covered by `@WebMvcTest` slices (D-37); repository queries only through the flow check.
5. Fixed: README says a signed-out visitor is sent to sign-in, any other signed-in user gets 404.
- Nits fixed: "append-only in code" (TD-11) in the README; HTTPS row names both cookies; TD-13 names the play-history call; STATUS item for "Popular on GameFlix"; the time-travel rows name the statuses each action needs. The D-108 to D-110 status cells were normalized to "Pending review" (the form every other Claude Code row uses); recorded in result.md.
