#!/bin/bash
# Run 11 AC-4: start v1.0-demo on a new volume (project r11baseline), snapshot tiers, then start
# run 11's code on the same volume and compare. Never prints .env.
set -u
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"; WT="${TMPDIR:-/tmp}/r11wt"; OUT="${TMPDIR:-/tmp}/r11-migrate.out"
export MYSQL_HOST_PORT=13307 AUTH_HOST_PORT=18080 WEB_HOST_PORT=18081 CATALOG_HOST_PORT=18082 SUBSCRIPTION_HOST_PORT=18083
dc() { docker compose -p r11baseline --env-file "$ROOT/.env" "$@"; }
q() { dc exec -T mysql sh -c "MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -N -e \"$1\"" < /dev/null; }
git -C "$ROOT" worktree add --detach "$WT" v1.0-demo > /dev/null 2>&1
cd "$WT" && scripts/build-jars.sh > $OUT.build1 2>&1 || { echo build1 failed; exit 1; }
dc up --build -d --wait --wait-timeout 300 > $OUT.up1 2>&1 || { echo up1 failed; exit 1; }
q "SELECT id, title, tier_rank FROM catalog.game ORDER BY id" > $OUT.before
git -C "$WT" checkout -q --detach 33a7ded
scripts/build-jars.sh > $OUT.build2 2>&1 || { echo build2 failed; exit 1; }
dc up --build -d --wait --wait-timeout 300 > $OUT.up2 2>&1 || { echo up2 failed; exit 1; }
q "SELECT g.id, g.title, (SELECT t.tier_rank FROM catalog.tier_schedule t WHERE t.game_id = g.id AND t.effective_from <= UTC_TIMESTAMP(6) ORDER BY t.effective_from DESC LIMIT 1) FROM catalog.game g ORDER BY g.id" > $OUT.after
q "SELECT CONCAT_WS(' ', version, description, success) FROM catalog.flyway_schema_history ORDER BY installed_rank" > $OUT.history
q "SHOW COLUMNS FROM catalog.game LIKE 'tier_rank'" > $OUT.column
dc down -v > /dev/null 2>&1
git -C "$ROOT" worktree remove --force "$WT"
echo done
