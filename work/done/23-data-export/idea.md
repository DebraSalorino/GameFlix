# Data export

## Goal
Let a signed-in account download its data from all three services as one JSON file through a
single-use link (REQ-DAT-001 to 003, 005 to 007). SPEC-R2 section 4.6.

## Who it is for
Any account holder exercising their right to their data.

## Behavior
- `POST /api/v1/users/me/exports` → Auth collects the account (never the password hash), its
  profiles and consent record, calls `GET /api/v1/me/export` on Catalog (favorites, play
  history for every profile) and on Subscription (subscriptions, invoices, sessions),
  forwarding the user's token, and stores one JSON document. → 201
  `{"exportId":7,"downloadToken":"<43 characters>","expiresAt":"<7 days ahead>"}`. Only the
  token's SHA-256 hash is stored. Audit `EXPORT_REQUESTED`.
- `GET /api/v1/exports/<token>` (no sign-in) → 200, `Content-Disposition: attachment;
  filename="gameflix-export.json"`, body with top-level keys `account`, `profiles`,
  `consent`, `catalog`, `subscription`. The token is marked used. Audit `EXPORT_DOWNLOADED`.
- Failure cases: the same link a second time → 410
  `{"message":"This download link has expired or was already used"}`; a link 8 days old →
  410; an unknown token → 410; Catalog or Subscription unreachable while collecting → 503 and
  no export row.
- Page: "Download my data" on the account page posts to `/account/export`, which shows the
  link once with its expiry date and "This link works once."

## Out of scope
Emailing the link (D-67). A zip archive. Scheduled or background collection.

## Constraints
Table `data_export`. Auth gains a small `SubscriptionClient` beside its `CatalogClient`. The
export never contains another user's data, a password hash, a token or a recovery code.

## Depends on
03-audit-and-correlation, 09-profiles-api, 14-play-history, 15-subscription-states.

## Done when
1. `scripts/verify.sh` passes.
2. Mockito tests in Auth: the document has the five keys; a failed service call stores
   nothing; the token is single use; an expired token is refused.
3. A test asserts the serialized export contains no `password` field.
4. Tests in Catalog and Subscription prove `me/export` returns only the caller's rows.
5. An integration test requests an export, downloads it once (200) and again (410).
6. `flow-check.sh` gains: request an export through the page and download it once.
