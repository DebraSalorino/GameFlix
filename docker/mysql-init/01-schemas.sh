#!/bin/bash
# =====================================================================
# MySQL first-start script (SPEC.md section 9).
# The official mysql image runs every script in /docker-entrypoint-initdb.d
# once, and only when the data volume is empty. This one creates:
#   - the three schemas: auth, catalog, subscription
#   - auth_test, the throwaway schema the auth integration tests use (D-27)
#   - one MySQL account per service, allowed into its own schema only
# The passwords come from environment variables that compose.yaml passes in
# from .env; no password is written in this file.
# =====================================================================

# Stop at the first failing command, and treat an unset variable as an error,
# so a missing password in .env fails loudly instead of creating an empty one.
set -eu

# Run the SQL below as root. The root password reaches mysql through the
# MYSQL_PWD environment variable instead of the command line, so it never
# shows up in the container's process list.
MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql -uroot <<SQL
CREATE DATABASE IF NOT EXISTS auth;
CREATE DATABASE IF NOT EXISTS auth_test;
CREATE DATABASE IF NOT EXISTS catalog;
CREATE DATABASE IF NOT EXISTS subscription;

-- SECURITY: least privilege. Each service can only reach its own schema, so a
-- bug or break-in in one service cannot read another service's tables.
CREATE USER IF NOT EXISTS 'gameflix_auth'@'%' IDENTIFIED BY '${AUTH_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON auth.* TO 'gameflix_auth'@'%';
GRANT ALL PRIVILEGES ON auth_test.* TO 'gameflix_auth'@'%';

CREATE USER IF NOT EXISTS 'gameflix_catalog'@'%' IDENTIFIED BY '${CATALOG_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON catalog.* TO 'gameflix_catalog'@'%';

CREATE USER IF NOT EXISTS 'gameflix_subscription'@'%' IDENTIFIED BY '${SUBSCRIPTION_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON subscription.* TO 'gameflix_subscription'@'%';

FLUSH PRIVILEGES;
SQL
