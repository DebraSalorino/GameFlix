#!/bin/bash
# =====================================================================
# Creates .env with a fresh random value for every secret (README step 2).
# Each password and the JWT secret is the output of "openssl rand -base64 32"
# (32 random bytes written as Base64, which is also what the JWT secret needs).
# Nothing is printed. .env is git-ignored. An existing .env is never overwritten.
#
# Usage, from the repository root:  scripts/make-env.sh
# =====================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="$ROOT/.env"

# Refuse to replace real secrets (and with them access to an existing database volume).
if [ -f "$ENV_FILE" ]; then
  echo ".env already exists; nothing changed."
  exit 0
fi

# One random Base64 value.
secret() {
  openssl rand -base64 32
}

{
  echo "MYSQL_ROOT_PASSWORD=$(secret)"
  echo "AUTH_DB_PASSWORD=$(secret)"
  echo "CATALOG_DB_PASSWORD=$(secret)"
  echo "SUBSCRIPTION_DB_PASSWORD=$(secret)"
  echo "JWT_SECRET=$(secret)"
  echo "ADMIN_EMAIL=admin@gameflix.test"
  echo "ADMIN_PASSWORD=$(secret)"
  echo "MYSQL_HOST_PORT=3307"
  echo "AUTH_HOST_PORT=8080"
  echo "WEB_HOST_PORT=8081"
  echo "CATALOG_HOST_PORT=8082"
  echo "SUBSCRIPTION_HOST_PORT=8083"
} > "$ENV_FILE"

# SECURITY: only the file's owner may read it.
chmod 600 "$ENV_FILE"
echo "Created .env with new random secrets."
