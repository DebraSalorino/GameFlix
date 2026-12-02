#!/bin/bash
# =====================================================================
# Runs one command with the values from .env loaded as environment
# variables, for local runs outside Docker (for example the auth
# integration tests or `./mvnw spring-boot:run`).
#
# Usage, from the repository root:
#     scripts/with-env.sh auth    ./mvnw test
#     scripts/with-env.sh catalog ./mvnw spring-boot:run
#
# The first argument names the service; it decides which MySQL account
# MYSQL_USER and MYSQL_PASSWORD are set to. The command then runs inside
# that service's folder. SECURITY: nothing from .env is printed.
# =====================================================================
set -eu

# The repository root: one folder above this script's folder.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SERVICE="$1"
shift

# set -a exports every variable that .env defines, so child processes see them.
set -a
. "$ROOT/.env"
set +a

# Pick the MySQL account for this service (created by docker/mysql-init/01-schemas.sh).
case "$SERVICE" in
  auth)         export MYSQL_USER=gameflix_auth;         export MYSQL_PASSWORD="$AUTH_DB_PASSWORD" ;;
  catalog)      export MYSQL_USER=gameflix_catalog;      export MYSQL_PASSWORD="$CATALOG_DB_PASSWORD" ;;
  subscription) export MYSQL_USER=gameflix_subscription; export MYSQL_PASSWORD="$SUBSCRIPTION_DB_PASSWORD" ;;
  web)          ;;
  *) echo "Unknown service: $SERVICE (use auth, catalog, subscription or web)"; exit 1 ;;
esac

# Run the command inside the module folder, for example auth-service/.
if [ "$SERVICE" = "web" ]; then
  cd "$ROOT/web-frontend"
else
  cd "$ROOT/$SERVICE-service"
fi
exec "$@"
