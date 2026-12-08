#!/bin/bash
# =====================================================================
# Resets the demo (docs/SPEC.md section 10, phase 7): deletes the GameFlix
# database volume, rebuilds the JARs and images, and starts the stack, so
# every seeder runs again on empty tables (100 games from seed/games.json
# with fresh license dates, 3 plans, 3 regions, the administrator).
#
# WARNING: this deletes every account, subscription and session in THIS
# project's Compose database. It touches nothing else on the Mac.
#
# Usage, from the repository root:  scripts/demo-reset.sh
# =====================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

# Stop this project's containers and delete its named volume (-v). The
# project name comes from this folder, so no other Compose project is affected.
docker compose down -v

# Rebuild the four JARs, then build the images and start everything.
scripts/build-jars.sh
docker compose up --build -d

# Wait until the frontend reports healthy (it starts only after the three services are healthy).
echo "Waiting for the stack to become healthy ..."
for attempt in $(seq 1 60); do
  if [ "$(docker compose ps --format '{{.Health}}' web-frontend)" = "healthy" ]; then
    docker compose ps
    echo "Ready: open http://localhost:${WEB_HOST_PORT:-8081}"
    exit 0
  fi
  sleep 5
done
echo "The stack did not become healthy in 5 minutes. Check: docker compose ps; docker compose logs"
exit 1
