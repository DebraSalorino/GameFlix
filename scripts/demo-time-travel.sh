#!/usr/bin/env bash
# =====================================================================
# demo-time-travel.sh: a DEMO TOOL, not a product feature.
#
# GameFlix renews subscriptions when their period ends, gives 7 days of grace when a
# (simulated) payment fails (docs/SPEC-R2.md section 7.4), and anonymizes a deleted account
# after 14 days (section 4.6). Waiting that long is not possible in a demo, so this script moves
# ONE user's date in THIS project's Compose MySQL, and the job does the rest on its next run.
#
#   scripts/demo-time-travel.sh <username> renew-due    period_end -> one minute ago
#                                                        (ACTIVE or CANCELED subscriptions)
#   scripts/demo-time-travel.sh <username> grace-over   grace_started_at -> 8 days ago
#                                                        (GRACE subscriptions)
#   scripts/demo-time-travel.sh <username> deletion-due deletion_requested_at -> 15 days ago
#                                                        (accounts PENDING_DELETION, run 24)
#
# It refuses to run unless the "mysql" container belongs to this folder's Compose project, so it
# can never change the MySQL server installed on this Mac or another project's database.
# It prints what it changed; it never prints .env or any password.
# =====================================================================
set -euo pipefail

usage() {
  echo "Usage: scripts/demo-time-travel.sh <username> renew-due|grace-over|deletion-due" >&2
  exit 1
}

[ "$#" -eq 2 ] || usage
USERNAME_ARG="$1"
ACTION="$2"

# The username goes into SQL, so only the characters a GameFlix username may have are allowed
# (the same rule as registration: letters, digits, "_" and "-", 3 to 30 characters).
if ! [[ "$USERNAME_ARG" =~ ^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$ ]]; then
  echo "Refusing: '$USERNAME_ARG' is not a valid GameFlix username." >&2
  exit 1
fi

# Run from the project folder, whatever the current directory.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# SAFETY: the container must be this folder's Compose "mysql" service, and running.
CONTAINER="$(docker compose ps -q mysql 2>/dev/null || true)"
if [ -z "$CONTAINER" ]; then
  echo "Refusing: this project's Compose MySQL is not running (docker compose up -d first)." >&2
  exit 1
fi
OWNER_DIR="$(docker inspect "$CONTAINER" --format '{{index .Config.Labels "com.docker.compose.project.working_dir"}}')"
if [ "$OWNER_DIR" != "$ROOT" ]; then
  echo "Refusing: the mysql container belongs to '$OWNER_DIR', not to $ROOT." >&2
  exit 1
fi

# Runs one SQL statement as root inside that container. MYSQL_PWD is read inside the container
# from its own environment, so the password never appears on this command line or in the output.
sql() {
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -e "$0"' "$1" < /dev/null
}

USER_ID="$(sql "SELECT id FROM auth.users WHERE username = '$USERNAME_ARG'")"
if [ -z "$USER_ID" ]; then
  echo "No GameFlix user named '$USERNAME_ARG'." >&2
  exit 1
fi

# Which table the action changes, and how its rows are named in the output.
TABLE="subscription.subscription"
LABEL="subscription"
JOB="The LifecycleJob applies the change on its next run (every GAMEFLIX_JOBS_INTERVAL_SECONDS)."

case "$ACTION" in
  renew-due)
    WHERE="user_id = $USER_ID AND status IN ('ACTIVE', 'CANCELED')"
    BEFORE="$(sql "SELECT CONCAT('subscription ', id, ' (', status, '): period_end ', period_end) FROM subscription.subscription WHERE $WHERE")"
    sql "UPDATE subscription.subscription SET period_end = UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE $WHERE"
    COLUMN="period_end"
    ;;
  grace-over)
    WHERE="user_id = $USER_ID AND status = 'GRACE'"
    BEFORE="$(sql "SELECT CONCAT('subscription ', id, ' (', status, '): grace_started_at ', grace_started_at) FROM subscription.subscription WHERE $WHERE")"
    sql "UPDATE subscription.subscription SET grace_started_at = UTC_TIMESTAMP(6) - INTERVAL 8 DAY WHERE $WHERE"
    COLUMN="grace_started_at"
    ;;
  deletion-due)
    TABLE="auth.users"
    LABEL="account"
    JOB="The AccountDeletionJob anonymizes it on its next run (every gameflix.jobs.interval-seconds, 60 by default)."
    WHERE="id = $USER_ID AND status = 'PENDING_DELETION'"
    BEFORE="$(sql "SELECT CONCAT('account ', id, ' (', status, '): deletion_requested_at ', deletion_requested_at) FROM auth.users WHERE $WHERE")"
    sql "UPDATE auth.users SET deletion_requested_at = UTC_TIMESTAMP(6) - INTERVAL 15 DAY WHERE $WHERE"
    COLUMN="deletion_requested_at"
    ;;
  *)
    usage
    ;;
esac

if [ -z "$BEFORE" ]; then
  echo "Nothing changed: '$USERNAME_ARG' has no $LABEL in the right status for $ACTION." >&2
  exit 1
fi
echo "Before:"
echo "$BEFORE"
echo "After:"
sql "SELECT CONCAT('$LABEL ', id, ' (', status, '): $COLUMN ', $COLUMN) FROM $TABLE WHERE $WHERE"
echo "$JOB"
