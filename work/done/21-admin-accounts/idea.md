# Administrator: accounts, subscriptions and overrides

## Goal
Let an administrator look up an account, change its region, unlock it, cancel its
subscription and create an entitlement override (REQ-ADM-004 to 006, 017 to 023). SPEC-R2
sections 4.7, 7.9 and 8.3.

## Who it is for
The administrator acting as support.

## Behavior
ADMIN only everywhere; USER → 403; every action audited.
- Auth: `GET /api/v1/admin/accounts?query=debra` → up to 20 accounts whose username or email
  contains it, each with userId, username, email, region, role, status, profileCount,
  lockedUntil, createdAt. A 1-character query → 400. `GET .../accounts/12` → one account.
- `PUT /api/v1/admin/accounts/12/region` `{"region":"UK"}` → 200; the next token issued for
  that user carries `UK`. `{"region":"XX"}` → 400.
- `POST /api/v1/admin/accounts/12/unlock` → 204; a locked account can sign in again at once.
- Subscription: `GET /api/v1/admin/accounts/12/subscription` → current subscription (or
  null), invoices, active sessions, overrides. Payment state is shown, never editable.
- `POST /api/v1/admin/accounts/12/subscription/cancel` → the same rule as the user's own
  cancel; 409 when not ACTIVE.
- `POST /api/v1/admin/overrides` `{"userId":12,"gameId":9,"reason":"Goodwill after outage",
  "expiresAt":"2026-12-20T00:00:00Z"}` → 201 and audit `OVERRIDE_CREATED`. Missing or past
  `expiresAt`, or a reason under 5 characters → 400. `GET /api/v1/admin/overrides?userId=12`.
- `PUT /api/v1/admin/accounts/12/subscription` → refused (REQ-ADM-023): no endpoint changes a
  price, a payment outcome or a billing date.
- Auth's security restricts `/api/v1/admin/**` to ADMIN (rule E-7, with its test).
- Page `/admin/accounts`: search, then one page per account combining Auth and Subscription
  data with Change region, Unlock, Cancel subscription and Create override forms.

## Out of scope
Catalog administration (run 20). Editing payment data. Deleting accounts as administrator.

## Constraints
The frontend combines the two services' answers; the services do not call each other for
this. If Subscription is unreachable the account page still shows the Auth data with a plain
notice.

## Depends on
05-lockout, 09-profiles-api, 15-subscription-states, 19-cache-and-overrides.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests in Auth: search, region change, unlock clears the lock and the count.
3. Mockito tests in Subscription: admin cancel; override created; each 400.
4. Web-slice tests prove 403 for USER on every endpoint in both services and the refusal of
   `PUT .../subscription`.
5. A test proves each action writes an audit row.
6. `flow-check.sh` gains: as administrator, find the flow user, create an override for a
   tier-3 game, and that user (with no plan) plays it.
