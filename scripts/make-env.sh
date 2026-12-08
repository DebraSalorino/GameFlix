#!/bin/bash
# =====================================================================
# Creates .env with a fresh random value for every secret (README step 2).
# If .env already exists, it only appends settings that later runs added
# and that are missing from it (never secrets, never printed).
# Each password and the JWT secret is the output of "openssl rand -base64 32"
# (32 random bytes written as Base64, which is also what the JWT secret needs).
# Nothing is printed. .env is git-ignored. An existing .env is never overwritten.
#
# Usage, from the repository root:  scripts/make-env.sh
# =====================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="$ROOT/.env"

# Non-secret settings added by release 2 runs, with their defaults. An existing .env gains any
# that it lacks; a new .env gets them all below.
NON_SECRET_DEFAULTS=(
  "JWT_KEY_ID=k1"
  "JWT_PREVIOUS_SECRET="
  "JWT_PREVIOUS_KEY_ID="
  # Local rate limits (D-87): high, because scripts/flow-check.sh signs in and registers often.
  # The SRS values (15, 30, 3) stay the defaults in .env.example and application.properties.
  "RATE_LIMIT_LOGIN_PER_ACCOUNT=100"
  "RATE_LIMIT_LOGIN_PER_IP=100"
  "RATE_LIMIT_REGISTER_PER_IP=100"
  # Local job interval (D-95): the renewal/grace job runs every 5 seconds, so the flow check need
  # not wait a minute; .env.example and application.properties keep 60.
  "GAMEFLIX_JOBS_INTERVAL_SECONDS=5"
  # GAMEFLIX_JOBS_ENABLED is deliberately not written (D-112): compose.yaml defaults it to true,
  # and in .env it would also reach the tests through with-env.sh and switch their jobs on.
)

# Refuse to replace real secrets (and with them access to an existing database volume):
# only append what is missing.
if [ -f "$ENV_FILE" ]; then
  # If the last line has no line break, add one first, so an appended key never sticks to the
  # last value (run 04 review).
  if [ -s "$ENV_FILE" ] && [ -n "$(tail -c1 "$ENV_FILE")" ]; then
    echo >> "$ENV_FILE"
  fi
  added=0
  for setting in "${NON_SECRET_DEFAULTS[@]}"; do
    key="${setting%%=*}"
    if ! grep -q "^${key}=" "$ENV_FILE"; then
      echo "$setting" >> "$ENV_FILE"
      added=$((added + 1))
    fi
  done
  echo ".env already exists; added $added missing setting(s), changed nothing else."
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
  for setting in "${NON_SECRET_DEFAULTS[@]}"; do
    echo "$setting"
  done
} > "$ENV_FILE"

# SECURITY: only the file's owner may read it.
chmod 600 "$ENV_FILE"
echo "Created .env with new random secrets."
