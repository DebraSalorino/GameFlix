# GameFlix

GameFlix is the access-control layer of a game subscription service: it decides who may play
which game, and does not stream games. It is Debra Salorino's HCDD 412 project (Penn State);
she must be able to explain every line on camera, so code she cannot explain is a failure even
if it works.

## Install, run, verify
- First time: `scripts/make-env.sh` (creates `.env`; never print it), then
  `scripts/build-jars.sh` and `docker compose up --build -d`. Open http://localhost:8081.
- Fresh demo data: `scripts/demo-reset.sh` (recreates this project's database volume).
- **Verify (the single definition of done): `scripts/verify.sh`.** Use
  `scripts/verify.sh quick` between steps (tests only) and the full form before finishing.
- Docker Desktop must be running. Use only this project's Compose MySQL (host port 3307).
  Never touch the MySQL servers installed on this Mac.

## Where things live
| Path | What |
|---|---|
| `auth-service/` (8080) | Accounts, passwords, tokens. Package `com.gameflix.auth`, schema `auth` |
| `catalog-service/` (8082) | Games, search, access rules. `com.gameflix.catalog`, schema `catalog` |
| `subscription-service/` (8083) | Plans, checkout, the access decision, play sessions. `com.gameflix.subscription`, schema `subscription` |
| `web-frontend/` (8081) | Thymeleaf pages that call the three services. `com.gameflix.web`, no database |
| `docs/SPEC.md` | Release 1 specification (built) |
| `docs/SPEC-R2.md` | Release 2 specification. Wins over SPEC.md where they disagree |
| `docs/architecture.md` | How the pieces fit and the hard constraints |
| `docs/conventions.md` | Stack rules, code style, secrets, records, commits. **Read before writing code** |
| `DECISION_LOG.md`, `docs/adr/` | Every decision and who made it. Never undo an accepted one silently |
| `docs/STATUS.md` | Where the last session stopped |
| `work/` | The unattended build: protocol, backlog, one folder per run |
| `scripts/` | verify, env, build, demo and flow-check scripts |

## Priority order for every decision
1. The course assignment requirements (`docs/SPEC.md` section 1).
2. `docs/SPEC-R2.md`, then `docs/SPEC.md`.
3. The simplest option that satisfies 1 and 2.

## Unattended build
For an unattended build, follow `work/RUN-PROTOCOL.md`. The order of runs is in
`work/backlog.md`.

## Never
- Never commit, log or print a secret. Never `git push --force` or `git reset --hard`.
- Never run `docker compose down -v` on anything but this project's stack, or `rm -rf` outside
  this folder.
- Never use email, Stripe, HTTPS certificates or any system outside this folder's Compose stack
  (D-65).
- Never move the tag `v1.0-demo`: it is the graded release 1 demo.
