# Review: 22-audit-viewer

Reviewer: independent code review (no part in the build). Scope: `git diff main...HEAD` on
`run/22-audit-viewer`, checked against spec.md (contract, AC-1..AC-6), idea.md, assumptions.md,
SPEC-R2 3.2 / 8.3 / 8.4, D-103, E-1/E-7, architecture.md and conventions.md.

What I ran: `work/active/22-audit-viewer/acceptance.sh` (18 passed, 0 failed, 0 skipped);
`web-frontend ./mvnw -B -q test` (all green; `AuditLogMergerTest` 8, `AdminAuditPagesWebTest` 11,
`AdminPagesWebTest` 19); read-only SQL on the three `audit_log` tables; a Thymeleaf check of
null in string concatenation (see 4). I did not sign in as administrator.

Checked and correct (no finding):
- The `AuditLogMerger` comparator: `.reversed()` is applied before `.thenComparing`, so it reverses
  only `occurredAt`. Ties go by service name ascending and then id descending, as the contract says.
  Within one service this matches the services' own `ORDER BY occurred_at DESC, id DESC`, so the
  exactness argument holds. `occurred_at` and `id` are NOT NULL in all three schemas, so a null
  sort key cannot happen with real data.
- Exactness of "all" page N: it fetches pages 0..N of each service, which is (N+1)*50 rows per
  service, and the merged top (N+1)*50 rows can only come from those. The merged page is the slice
  `[N*50, N*50+50)`. One-service mode asks for that service's page N and slices page 0 of it.
  Both are correct.
- `hasNext` = sum of the answering services' `totalElements` > (N+1)*50. This is correct for "all"
  and for one service, and it is false past the end.
- Escaping: every cell uses `th:text`, `before`/`after` are in `<code>`, and the test proves `<b>`
  is escaped. There is no `th:utext` and no script.
- Accessibility: caption, `scope="col"` on every header, labelled `select#service`, the badge has
  visible text, `nav aria-label`, and the landmarks come from the fragments.
- `#temporals.format(instant, pattern, 'UTC')` in Thymeleaf 3.1.5 takes a ZoneId, so times really
  are UTC.
- Error handling: only `ResourceAccessException` and `HttpServerErrorException` hide a service.
  A 401 or 4xx still reaches `ServiceErrorHandler`, as assumptions.md item 4 says.

## Findings

1. **should-fix: an unbounded `page` makes the web tier send unbounded calls, and huge values
   overflow.** `AdminAuditPageController.java:95` (loop), `:122` (hasNext), `AuditLogMerger.java:47`.
   The services cap `size` at 50 but put no upper bound on `page` (`AuditPageParams`: only `@Min(0)`).
   For "all", the loop asks every service for every page from 0 to N, even after the service's
   last page.
   - `/admin/audit?page=1000000` sends about 3,000,001 HTTP calls in one request thread. Each call
     also runs a COUNT and an OFFSET query. The log only has 169 rows (auth 119, catalog 47,
     subscription 3).
   - `page=2147483647`: `p <= wantedPage` is always true, so `p++` wraps to a negative number. The
     loop only ends when a service answers 400 for a negative page, after about 2^31 calls per
     service.
   - If the loop is fixed to stop early, the merger's `page * pageSize` overflows int for
     page > 42,949,672. `from` is then negative, `subList` throws, and the page is a 500.
   - `(long) (wantedPage + 1)` overflows before the cast at `Integer.MAX_VALUE`, so `hasNext` is
     true and the "Older" link points at a negative page.

   Only an administrator can trigger this, and SameSite=Strict blocks a cross-site link, so it is
   not a security hole. Still, one edited URL ties up a Tomcat thread and hammers all three
   databases for hours. KNOWN_LIMITATIONS and assumption 1 present deep pages as "costs more
   calls", which understates it. The fix is small and explainable:
   - Stop each service's loop once `p >= answer.totalPages() - 1` (the rest is empty).
   - Compute offsets in `long` (or clamp `page` to a sane maximum, such as the page count from
     the first answer).
   - Add one controller test: page far past the end leads to few calls and no 500.

2. **should-fix: a flow-check step can PASS when the page fails.**
   `scripts/flow-check.sh:691-696` (`check_admin_audit`). "audit filter shows Auth only" passes
   whenever the HTML lacks `OVERRIDE_CREATED`. That includes an empty body (expired session leading
   to a 302 to /login, which curl does not follow), the 404 page, the error page, and a page whose
   Auth section was hidden as unreachable. Negative checks should also prove
   the positive state, as the run 21 review did for "Subscribe to play this game.". Check that the
   answer is a 200 audit page for the Auth filter, for example by checking that the
   `value="auth" selected` option and the `Audit log` heading are present (plus, if the flow
   reliably writes one, an Auth action such as the profile delete's `PROFILE_DELETED`), and that
   "could not be reached" is absent.
   Related weakness: the first two checks only grep `GAME_CREATED` / `OVERRIDE_CREATED`. A row left
   by an earlier flow run on page 0 would also satisfy them, so they do not prove that this run's
   rows appear. Matching this run's game id (`$game_path`'s number as `GAME <id>`) would.

3. **should-fix: KNOWN_LIMITATIONS still says the audit log is not built.**
   `docs/KNOWN_LIMITATIONS.md:24`. The row "Audit log | REQ-ADM-024; REQ-CMP-009, 010 | Not needed
   for the demo." remains, while this run removed the viewer row and D-103 / the walkthrough claim
   REQ-ADM-024. The records now contradict each other on the exact requirement this run delivers.
   Debra would be asked about this on camera. Delete or reword that row.
   `docs/VERIFICATION.md:57` (run 20 row) also still says "Show the audit history on the game page
   (run 22)", which run 22 did not do. Reword that "not proven / next" note.

4. **nit: "Resource" shows "GAME null" when `resource_id` is null.** `admin/audit.html:44`.
   `resource_id` is nullable in all three schemas (Auth's `AuditLogEntry` says "which one, or
   null"). I confirmed that Thymeleaf's `+` writes a null operand as the text `null`
   (`<td>GAME null</td>`). There are no such rows today, so this does not show now. Use
   `${e.resourceId} ?: ''`, as the other cells use `?: '—'`.

5. **nit: if a service fails part-way, its rows are dropped but its total still counts in
   `hasNext`.** `AdminAuditPageController.java:95-107`. `totalRows` is added after page 0. If page
   1 then throws `ResourceAccessException`, the service is listed as missing and its rows dropped,
   but its count stays in `totalRows`. "Older" can then appear for rows that are not shown. Add the
   total only after the loop succeeds.

6. **nit: the multi-call read can show a duplicate or skip a row.** `AdminAuditPageController.java:95`.
   Pages 0..N of one service are separate requests. A row written between them (for example
   another user's sign-in on Auth) shifts the pages, so one row appears twice and one is skipped.
   This is acceptable for a demo but not stated. Add a clause to the KNOWN_LIMITATIONS row.

7. **nit: the spec and the code disagree on which errors hide a service.** spec.md line 14 says
   "A service that throws `RestClientException` is left out". The code, deliberately per assumption
   4, catches only `ResourceAccessException | HttpServerErrorException`. The code is the better
   choice, but the contract was not updated, and D-103 says only "unreachable".

8. **nit: test gaps for behavior the code has.** `AdminAuditPagesWebTest`:
   - The 5xx path (`HttpServerErrorException`) hides a service, but only `ResourceAccessException`
     is tested.
   - Nothing proves that a 401/400 from one service is not swallowed. This is the exact run 21
     lesson that assumption 4 cites.
   - No test for a negative `page` becoming 0.
   - No test that "Older" is absent when everything fits, or that "Newer" appears on page > 0.
   - The controller-level AC-1 test (`audit_allPageOne_...`) verifies only which pages were
     requested, not the rendered rows. Its mocks return the same row for every page, so the page
     shows duplicates and still passes. Exactness is proven only in `AuditLogMergerTest`.

   That is acceptable, but a controller test with distinct page-0/page-1 answers would tie AC-1
   end to end.

9. **nit: wrong outcome value in a Javadoc.** `dto/AuditEntry.java:16` (Javadoc `@param outcome`)
   says "SUCCESS or FAILURE". SPEC-R2 3.2 and the `AuditOutcome` enum say `SUCCESS` or `DENIED`.

No blockers. Findings 1 to 3 should be fixed before the run is marked done. 4 to 9 are minor.

## Resolution

| # | Outcome |
|---|---|
| 1 | Fixed. Each service's loop stops at its first empty page; offsets and `hasNext` use `long`. Test `audit_hugePage_stopsAtTheEnd` (page 2147483647: no service asked for page 2, an empty page, no error). |
| 2 | Fixed. The flow check looks for this run's rows (`GAME_CREATED GAME <this run's id>`, and the override's after-value naming this run's user) and the Auth-only view must contain Auth rows and no "could not be reached" before the missing `OVERRIDE_CREATED` counts. |
| 3 | Fixed. The deferred "Audit log" row is gone from KNOWN_LIMITATIONS; the run 20 VERIFICATION note is reworded. |
| 4 | Fixed: a null resource id shows nothing, not "null". |
| 5 | Fixed: a service's total is added only after all its pages arrived. |
| 6 | Recorded in the KNOWN_LIMITATIONS row (a row written meanwhile can appear twice or be skipped). |
| 7 | Fixed: the spec names the two exceptions that hide a service. |
| 8 | Fixed: `audit_serviceAnswers503_isNamedAsMissing`, `audit_serviceAnswers401_signsOut`, `audit_negativePage_isPageZero`, `audit_allPageOne_showsTheRightRows` (distinct rows per page, Newer/Older links). |
| 9 | Fixed: SUCCESS or DENIED. |
