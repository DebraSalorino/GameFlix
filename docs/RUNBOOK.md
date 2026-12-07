# GameFlix runbook

Operational steps for the Compose stack on one machine. Started by run 04 (SPEC-R2 section 3.3);
run 28 completes it (start, stop, roll back to a tag).

## Rotating the signing key

The Auth Service signs every token with `JWT_SECRET` and writes `JWT_KEY_ID` in the token
header as `kid`. Catalog and Subscription pick the key by that `kid`: the current key, or the
previous key while one is configured (`KeyIdJwtDecoder`). An access token lives at most 15
minutes, so a rotation signs nobody out of those two services.

1. In `.env`, copy the current values into the previous ones:
   `JWT_PREVIOUS_SECRET=<the current JWT_SECRET>` and `JWT_PREVIOUS_KEY_ID=<the current JWT_KEY_ID>`
   (for example `k1`).
2. Set a new secret and a new id: `JWT_SECRET=$(openssl rand -base64 32)` (paste the output;
   never print `.env`) and `JWT_KEY_ID=k2`.
3. Restart all services so they read the new values: `docker compose up -d` (Compose recreates
   the containers whose environment changed).
4. Wait 15 minutes (the longest an access token lives). Then empty `JWT_PREVIOUS_SECRET` and
   `JWT_PREVIOUS_KEY_ID` and run `docker compose up -d` again.

During step 4 the Auth Service itself checks `/api/users/me` with the new key only, so a page
that calls it with an old token gets a 401 and the frontend asks that user to sign in again
(known limitation; only Catalog and Subscription accept the previous key, SPEC-R2 3.3).

A token whose `kid` names neither key is refused with 401. A previous secret without a previous
id stops Catalog and Subscription at startup, so the mistake cannot go unnoticed.
