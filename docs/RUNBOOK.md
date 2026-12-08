# GameFlix runbook

Operational steps for the Compose stack on one machine (SPEC-R2 sections 3.3, 3.6, 10 and 12).
Every command runs from the repository root. Never print `.env`.

## Start
First time only: `scripts/make-env.sh` (creates `.env`) and `scripts/build-jars.sh`. Then:
```bash
docker compose up --build -d --wait
```
`--wait` returns when MySQL and the four applications are healthy. After a code change, run
`scripts/build-jars.sh` again first: the images copy each module's `target/*.jar`. Open
http://localhost:8081.

## Stop (keeps the data)
```bash
docker compose down
```
The database lives in the named volume `mysql_data`, so the next `docker compose up -d` finds
every account and subscription again. Never add `-v` here: that deletes the volume.

## Logs
```bash
docker compose logs -f subscription-service      # one service, following
docker compose logs --tail 200                   # the last lines of every container
```
Passwords, tokens and request bodies are never logged. To follow one request across services,
use the audit logs instead (`/admin/audit` as the administrator): the frontend sends one
`X-Correlation-Id` to every service it calls, and each audit row stores it.

## Health
```bash
docker compose ps                                # each container should say "healthy"
curl -s http://localhost:8080/actuator/health    # 8081, 8082 and 8083 the same
```
Each container's health check calls its own `/actuator/health`; the frontend starts only after
the three services are healthy, and the services only after MySQL is.

## Fresh data (destructive)
```bash
scripts/demo-reset.sh
```
It runs `docker compose down -v` for this project only: **every local account, subscription,
session, favorite and audit row is deleted**. It then rebuilds the JARs and images, starts the
stack and waits for the frontend, so the seeders run on empty tables (100 games, 3 plans, the
region currencies, the administrator).

## Roll back to a tag (`v1.0-demo`)
`v1.0-demo` is the graded release 1 demo (commit `8556170`, D-66). Never move this tag.
1. Make the working tree clean (commit or stash; `git status` shows nothing).
2. `git checkout v1.0-demo` (a detached HEAD).
3. `scripts/demo-reset.sh` (deletes the data, see above; release 1 code expects a release 1
   database).

Back to release 2: `git checkout main`, then `scripts/demo-reset.sh` again.

## Rotating the signing key

The Auth Service signs every token with `JWT_SECRET` and writes `JWT_KEY_ID` in the token
header as `kid`. Catalog and Subscription pick the key by that `kid`: the current key, or the
previous key while one is configured (`KeyIdJwtDecoder`). An access token lives at most 15
minutes, so a rotation signs nobody out of those two services.

1. In `.env`, copy the current values into the previous ones:
   `JWT_PREVIOUS_SECRET=<the current JWT_SECRET>` and `JWT_PREVIOUS_KEY_ID=<the current JWT_KEY_ID>`
   (for example `k1`).
2. Set a new secret and a new id: run `openssl rand -base64 32` in a terminal and paste its
   output as the value of `JWT_SECRET` (`.env` does not run commands; never print `.env`), and
   set `JWT_KEY_ID=k2` — it must differ from `JWT_PREVIOUS_KEY_ID`.
3. Restart all services so they read the new values: `docker compose up -d` (Compose recreates
   the containers whose environment changed).
4. Wait 15 minutes (the longest an access token lives). Then empty `JWT_PREVIOUS_SECRET` and
   `JWT_PREVIOUS_KEY_ID` and run `docker compose up -d` again.

Between steps 3 and 4 the Auth Service itself checks `/api/users/me` with the new key only, so a page
that calls it with an old token gets a 401 and the frontend asks that user to sign in again
(known limitation; only Catalog and Subscription accept the previous key, SPEC-R2 3.3).

A token whose `kid` names neither key is refused with 401. A previous secret without a previous
id, or a previous id equal to the current one, stops Catalog and Subscription at startup, so
those mistakes cannot go unnoticed.

## The jobs switch
Two services run scheduled jobs: Subscription's `LifecycleJob` (renewals, grace, past due,
expiry, scheduled downgrades, stale play sessions) and Auth's `AccountDeletionJob` (anonymizes
accounts 14 days after a deletion request). Both start only when the property
`gameflix.jobs.enabled` is true (`SchedulingConfig`, SPEC-R2 3.6).

| Setting | Where | Default |
|---|---|---|
| `gameflix.jobs.enabled`, environment variable `GAMEFLIX_JOBS_ENABLED` | `.env`, passed by `compose.yaml` to auth and subscription (D-112) | `true`; the tests set `false` |
| `gameflix.jobs.interval-seconds` in subscription, environment variable `GAMEFLIX_JOBS_INTERVAL_SECONDS` | `.env`, passed by `compose.yaml` | 60; `scripts/make-env.sh` writes 5 (D-95) |
| `gameflix.jobs.interval-seconds` in auth | auth `application.properties` | 60 (no variable) |

To switch the jobs off in the Compose stack, add `GAMEFLIX_JOBS_ENABLED=false` to `.env` and run
`docker compose up -d` (Compose recreates auth-service and subscription-service; since run 29,
D-112). Remove the line again before `scripts/verify.sh`: `scripts/with-env.sh` exports `.env` to
the tests, and the variable would override their `false` (an empty or missing value is `true`
in Compose). Outside Docker:
`GAMEFLIX_JOBS_ENABLED=false scripts/with-env.sh subscription ./mvnw spring-boot:run`.
With the jobs off, nothing renews, expires or is anonymized, and stale sessions stay open.

## Demo time travel (a demo tool, not a product feature)
```bash
scripts/demo-time-travel.sh <username> renew-due      # subscription period end -> 1 minute ago
scripts/demo-time-travel.sh <username> grace-over     # grace period start -> 8 days ago
scripts/demo-time-travel.sh <username> deletion-due   # deletion request -> 15 days ago
```
It changes one user's date in this project's Compose MySQL (it refuses any other container) and
prints the row before and after; the job above does the rest on its next run. It needs the jobs
switched on.
