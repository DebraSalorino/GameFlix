# Walkthrough: from `docker compose up` to a green pipeline (M-08)

SPEC: docs/SPEC.md section 9. Assignment requirements A-09, A-10, A-11.

## Starting the stack (`scripts/build-jars.sh`, then `docker compose up --build -d`)

| Step | File | What happens |
|---|---|---|
| 1 | `scripts/build-jars.sh` | Runs `./mvnw -q -B clean package -DskipTests` in each of the four modules, producing `target/*.jar`. |
| 2 | `compose.yaml` → `mysql` | Starts MySQL 8.0 with the named volume `mysql_data`. On an empty volume, `docker/mysql-init/01-schemas.sh` creates the schemas `auth`, `auth_test`, `catalog`, `subscription` and one account per service with passwords from `.env`. The health check pings MySQL every 10 s. |
| 3 | `compose.yaml` → three API services | Each `depends_on: mysql: condition: service_healthy`, so none starts before MySQL answers. Each gets its own `SPRING_DATASOURCE_URL` (host `mysql`, port 3306), its own `MYSQL_USER`/`MYSQL_PASSWORD`, and the shared `JWT_SECRET`. Subscription also gets `CATALOG_BASE_URL=http://catalog-service:8082`. |
| 4 | `<module>/Dockerfile` | `eclipse-temurin:21-jre-alpine`, creates user and group 10001, copies `target/*.jar` as `app.jar`, `USER 10001:10001`, `java -jar app.jar`. No secret is in the image. |
| 5 | Each service's `DataSeeder` | On empty tables: admin account (Auth), 11 genres and 100 games from `seed/games.json` (Catalog, run 31), 3 plans and 3 region currencies (Subscription). |
| 6 | Health checks | Each application container runs `wget -qO- http://localhost:<port>/actuator/health`; only `/actuator/health` is exposed. |
| 7 | `compose.yaml` → `web-frontend` | Waits until all three services are healthy, then starts on port 8081 with the three service URLs. |

`scripts/demo-reset.sh` runs `docker compose down -v` (this project's own volume only), rebuilds
and starts again, so the demo always begins from fresh seed data.

## The pipeline (`.github/workflows/ci.yml`)
On every push and pull request to `main`, four parallel jobs (a matrix over the modules):
1. `actions/checkout` and `actions/setup-java` (Java 21, Maven cache) — every action pinned to a
   full commit hash, with its release in a comment.
2. A random single-use `JWT_SECRET` (masked in the log).
3. `./mvnw -B clean verify` — tests and JAR. Auth's integration tests use the job's MySQL
   service container on port 3307; the other modules' tests need no database.
4. Upload `target/surefire-reports/` as `test-reports-<module>`.
5. `docker build -t gameflix-<module>:<commit hash> .`
6. `anchore/sbom-action` (Syft 1.56.0) writes a CycloneDX JSON SBOM; it is uploaded as
   `sbom-<module>`.
7. `aquasecurity/trivy-action` (Trivy 0.76.1) scans the image with `severity: CRITICAL`,
   `exit-code: 1` — any CRITICAL finding fails the job.
The workflow has `permissions: contents: read` only.

The gate proved itself on this Mac: the first scan failed on four CRITICAL Tomcat CVEs, fixed by
`tomcat.version` 11.0.29 (D-54). Evidence: `docs/evidence/phase-5.txt`, `docs/evidence/trivy-*.txt`,
`docs/evidence/sbom/`.
