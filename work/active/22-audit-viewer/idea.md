# Audit viewer

## Goal
Show the administrator what happened across the three services in one page (REQ-ADM-024).
SPEC-R2 section 8.3.

## Who it is for
The administrator, and Debra in the demo.

## Behavior
- `/admin/audit` calls `GET /api/v1/admin/audit` on Auth, Catalog and Subscription and shows
  the rows newest first: time, service, actor, action, resource, outcome, source address,
  correlation id, and the before and after values.
- A filter chooses one service or all. Paging of 50.
- Example: after run 20's flow, the page shows `GAME_CREATED` and `GAME_STATUS_CHANGED` from
  Catalog; after a lockout it shows `ACCOUNT_LOCKED` from Auth.
- Rows that share a correlation id are visibly grouped (the same id links a frontend request
  to what each service did).
- Failure cases: one service unreachable → the page still shows the others with a notice
  naming the missing service; a USER gets the 404 page.

## Out of scope
Editing or deleting audit rows. Export of the log. Search.

## Constraints
No JavaScript. Before and after values are shown as text, escaped by Thymeleaf. The page is
read-only.

## Depends on
20-admin-catalog, 21-admin-accounts.

## Done when
1. `scripts/verify.sh` passes.
2. A controller test proves rows from three services are merged newest first.
3. A controller test proves the page renders with a notice when one client throws.
4. A controller test proves a USER gets 404.
5. `flow-check.sh` gains: after the administrator steps, `/admin/audit` contains
   `GAME_CREATED` and `OVERRIDE_CREATED`.
