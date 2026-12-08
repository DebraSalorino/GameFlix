#!/usr/bin/env bash
# =====================================================================
# Acceptance checks for run 29-follow-ups (spec.md AC-1 to AC-7).
#   AC-1  the flow-check part: scripts/flow-check.sh asks the catalog page
#         for q=embr+was and expects "Ember Wastes Run" (the unit-test part
#         is in catalog-service GameServiceTest, run 29 section).
#   AC-3  V8__user_id_indexes.sql only creates the two indexes; V1 to V7
#         are byte-for-byte the same as on main; schema.sql shows them;
#         live: information_schema has both indexes in the right column
#         order and every user_id column in auth, catalog and subscription
#         leads some index.
#   AC-4  compose.yaml passes GAMEFLIX_JOBS_ENABLED (default true) to
#         auth-service and subscription-service only; .env.example has it
#         with a comment; make-env.sh does not write it
#         (assumptions.md A-1); the comment above
#         gameflix.jobs.enabled in both application.properties names
#         compose.yaml; live: the running containers see "true".
#   AC-5  docs/evidence/load-check-after-indexes.txt has five report lines;
#         docs/PERFORMANCE.md has a run 29 section with one row per
#         threshold holding the run 27 value and the new value, and the
#         new value and PASS or MISS match the evidence.
#   AC-6  SPEC-R2 6.4 names D-113 and "lowest"; KNOWN_LIMITATIONS no
#         longer says "embr was" finds nothing.
#   AC-7  DECISION_LOG has D-111 to D-113 by Debra on Claude (chat)'s
#         recommendation; work/backlog.md has run 29.
# AC-2 is unit tests only; AC-8 is scripts/verify.sh.
#
#   work/active/29-follow-ups/acceptance.sh
#
# Needs bash, git, awk and sed. The live checks need this project's
# Compose stack running (they print SKIP otherwise) and pass only after
# the new images are deployed. The MySQL root password is read inside the
# mysql container and never leaves it; .env is never read here.
# Prints PASS, FAIL or SKIP per check and a TOTAL; exits 1 if any FAIL.
# =====================================================================
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$ROOT" || exit 2

MIGRATIONS="subscription-service/src/main/resources/db/migration"
V8="$MIGRATIONS/V8__user_id_indexes.sql"
SCHEMA_DOC="subscription-service/schema.sql"
COMPOSE="compose.yaml"
ENV_EXAMPLE=".env.example"
MAKE_ENV="scripts/make-env.sh"
FLOW_CHECK="scripts/flow-check.sh"
EVIDENCE="docs/evidence/load-check-after-indexes.txt"
REPORT="docs/PERFORMANCE.md"
SPEC="docs/SPEC-R2.md"
LIMITS="docs/KNOWN_LIMITATIONS.md"
DECISIONS="DECISION_LOG.md"
BACKLOG="work/backlog.md"
JOBS_LINE='GAMEFLIX_JOBS_ENABLED: ${GAMEFLIX_JOBS_ENABLED:-true}'
PROPOSER="Debra (on Claude (chat)'s recommendation)"

# The five thresholds and their run 27 values: "threshold|run 27 value" (docs/PERFORMANCE.md).
TARGETS=(
  "p95 < 300 ms|155"
  "p95 < 500 ms|11"
  "p95 < 1200 ms|195"
  "p95 < 100 ms|236"
  "p99 < 250 ms|309"
)

PASSED=0
FAILED=0
SKIPPED=0

# Prints a PASS line and counts it.
pass() { echo "PASS $1"; PASSED=$((PASSED + 1)); }
# Prints a FAIL line and counts it.
fail() { echo "FAIL $1"; FAILED=$((FAILED + 1)); }
# Prints a SKIP line and counts it.
skip() { echo "SKIP $1"; SKIPPED=$((SKIPPED + 1)); }

# Turns "p95 < 300 ms" into an extended regex that also accepts "&lt;" and any spacing;
# threshold_regex adds "no digit after", so "p95 < 100" does not match "p95 < 1000".
threshold_core() {
  printf '%s' "$1" | awk '{printf "%s[[:space:]]*(<|&lt;)[[:space:]]*%s", $1, $3}'
}
threshold_regex() {
  printf '%s([^0-9]|$)' "$(threshold_core "$1")"
}

# Succeeds when stdin holds the number $1 on its own (not part of a longer number).
has_number() {
  grep -Eq "(^|[^0-9])$1([^0-9]|$)"
}

# Prints the last PASS or MISS word on stdin's lines, nothing if none.
verdict_of() {
  grep -Eo '(^|[^A-Za-z])(PASS|MISS)([^A-Za-z]|$)' | grep -Eo 'PASS|MISS' | tail -n 1
}

# Prints the lines of one top-level service block of compose.yaml ("  name:" at two spaces).
compose_block() {
  awk -v name="$1" '
    $0 ~ "^  " name ":[[:space:]]*$" { inside = 1; next }
    inside && /^  [^ #]/ { inside = 0 }
    inside && /^[^ #]/ { inside = 0 }
    inside { print }
  ' "$COMPOSE"
}

# Succeeds when the Compose service $1 is running (this project's stack only).
service_running() {
  docker compose ps --status running --services 2>/dev/null | grep -qx "$1"
}

# Runs the SQL on stdin as MySQL root inside this project's mysql container; the password is
# expanded by the container's own shell, so it never appears here.
mysql_root() {
  docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -B' 2>/dev/null
}

# --- AC-1: the flow check -----------------------------------------------------------------
check_flow() {
  if grep -Eq 'q=embr(\+|%20)was' "$FLOW_CHECK" \
    && grep -E -A3 'q=embr(\+|%20)was' "$FLOW_CHECK" | grep -Fq 'Ember Wastes Run'; then
    pass "AC-1: $FLOW_CHECK requests q=embr+was and expects \"Ember Wastes Run\""
  else
    fail "AC-1: $FLOW_CHECK requests q=embr+was and expects \"Ember Wastes Run\""
  fi
}

# --- AC-3: the migration ------------------------------------------------------------------
check_migration_file() {
  if [ ! -f "$V8" ]; then
    fail "AC-3: $V8 exists"
    return
  fi
  pass "AC-3: $V8 exists"
  # The statements: comment lines and blank lines removed, joined, split on ";".
  local statements
  statements="$(grep -Ev '^[[:space:]]*(--|#|$)' "$V8" | tr '\n' ' ' | tr ';' '\n' \
    | sed -E 's/[[:space:]]+/ /g; s/^ //; s/ $//; s/`//g' | grep -v '^$')"
  local count
  count="$(printf '%s\n' "$statements" | grep -c .)"
  if [ "$count" -eq 2 ]; then
    pass "AC-3: $V8 has exactly two statements"
  else
    fail "AC-3: $V8 has exactly two statements (found $count)"
  fi
  if printf '%s\n' "$statements" | grep -Eiv '^CREATE INDEX ' | grep -q .; then
    fail "AC-3: every statement in $V8 is a CREATE INDEX"
  else
    pass "AC-3: every statement in $V8 is a CREATE INDEX"
  fi
  if printf '%s\n' "$statements" \
    | grep -Eiq '^CREATE INDEX ix_play_session_user_ended ON play_session ?\( ?user_id ?, ?ended_at ?\)$'; then
    pass "AC-3: $V8 creates ix_play_session_user_ended ON play_session (user_id, ended_at)"
  else
    fail "AC-3: $V8 creates ix_play_session_user_ended ON play_session (user_id, ended_at)"
  fi
  if printf '%s\n' "$statements" \
    | grep -Eiq '^CREATE INDEX ix_subscription_user_status ON subscription ?\( ?user_id ?, ?status ?\)$'; then
    pass "AC-3: $V8 creates ix_subscription_user_status ON subscription (user_id, status)"
  else
    fail "AC-3: $V8 creates ix_subscription_user_status ON subscription (user_id, status)"
  fi
}

check_committed_migrations() {
  local file name
  for file in "$MIGRATIONS"/V[1-7]__*.sql; do
    name="${file##*/}"
    if ! git cat-file -e "main:$file" 2>/dev/null; then
      fail "AC-3: $name exists on main"
      continue
    fi
    if git show "main:$file" | cmp -s - "$file"; then
      pass "AC-3: $name is unchanged from main"
    else
      fail "AC-3: $name is unchanged from main"
    fi
  done
}

check_schema_doc() {
  local index
  for index in ix_play_session_user_ended ix_subscription_user_status; do
    if grep -Fq -- "$index" "$SCHEMA_DOC"; then
      pass "AC-3: $SCHEMA_DOC (regenerated) shows $index"
    else
      fail "AC-3: $SCHEMA_DOC (regenerated) shows $index"
    fi
  done
}

check_live_indexes() {
  if ! command -v docker >/dev/null 2>&1 || ! service_running mysql; then
    skip "AC-3 live: the mysql container is not running"
    return
  fi
  local indexes
  indexes="$(mysql_root <<'SQL'
SELECT INDEX_NAME, TABLE_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = 'subscription'
  AND INDEX_NAME IN ('ix_play_session_user_ended', 'ix_subscription_user_status')
GROUP BY INDEX_NAME, TABLE_NAME;
SQL
)"
  if [ $? -ne 0 ]; then
    skip "AC-3 live: MySQL did not answer"
    return
  fi
  if printf '%s\n' "$indexes" | grep -Eq '^ix_play_session_user_ended[[:space:]]+play_session[[:space:]]+user_id,ended_at$'; then
    pass "AC-3 live: ix_play_session_user_ended is play_session (user_id, ended_at)"
  else
    fail "AC-3 live: ix_play_session_user_ended is play_session (user_id, ended_at) (not deployed yet?)"
  fi
  if printf '%s\n' "$indexes" | grep -Eq '^ix_subscription_user_status[[:space:]]+subscription[[:space:]]+user_id,status$'; then
    pass "AC-3 live: ix_subscription_user_status is subscription (user_id, status)"
  else
    fail "AC-3 live: ix_subscription_user_status is subscription (user_id, status) (not deployed yet?)"
  fi
  # Every table with a user_id column, in the three schemas, that has no index starting with it.
  local unindexed
  unindexed="$(mysql_root <<'SQL'
SELECT CONCAT(c.TABLE_SCHEMA, '.', c.TABLE_NAME)
FROM information_schema.COLUMNS c
WHERE c.COLUMN_NAME = 'user_id'
  AND c.TABLE_SCHEMA IN ('auth', 'catalog', 'subscription')
  AND NOT EXISTS (
    SELECT 1 FROM information_schema.STATISTICS s
    WHERE s.TABLE_SCHEMA = c.TABLE_SCHEMA AND s.TABLE_NAME = c.TABLE_NAME
      AND s.COLUMN_NAME = 'user_id' AND s.SEQ_IN_INDEX = 1)
ORDER BY 1;
SQL
)"
  if [ -z "$unindexed" ]; then
    pass "AC-3 live: every user_id column in auth, catalog and subscription leads an index"
  else
    fail "AC-3 live: every user_id column leads an index (missing: $(printf '%s' "$unindexed" | tr '\n' ' '))"
  fi
}

# --- AC-4: the jobs switch ----------------------------------------------------------------
check_compose() {
  local service settings
  for service in auth-service subscription-service; do
    settings="$(compose_block "$service" | grep -Ev '^[[:space:]]*#')"
    if printf '%s\n' "$settings" | grep -Fq -- "$JOBS_LINE"; then
      pass "AC-4: $COMPOSE $service has \"$JOBS_LINE\""
    else
      fail "AC-4: $COMPOSE $service has \"$JOBS_LINE\""
    fi
  done
  for service in catalog-service web-frontend; do
    settings="$(compose_block "$service" | grep -Ev '^[[:space:]]*#')"
    if [ -z "$settings" ]; then
      fail "AC-4: $COMPOSE has a $service block"
    elif printf '%s\n' "$settings" | grep -Fq 'GAMEFLIX_JOBS_ENABLED'; then
      fail "AC-4: $COMPOSE $service does not get GAMEFLIX_JOBS_ENABLED (it has no job)"
    else
      pass "AC-4: $COMPOSE $service does not get GAMEFLIX_JOBS_ENABLED (it has no job)"
    fi
  done
}

check_env_example() {
  if grep -Eq '^GAMEFLIX_JOBS_ENABLED=true[[:space:]]*$' "$ENV_EXAMPLE"; then
    pass "AC-4: $ENV_EXAMPLE has GAMEFLIX_JOBS_ENABLED=true"
  else
    fail "AC-4: $ENV_EXAMPLE has GAMEFLIX_JOBS_ENABLED=true"
  fi
  # Its block: the lines since the last blank line before the setting must include a comment.
  local commented
  commented="$(awk '
    /^[[:space:]]*$/ { block = ""; next }
    /^GAMEFLIX_JOBS_ENABLED=/ { if (block ~ /#/) print "yes"; exit }
    { block = block $0 "\n" }
  ' "$ENV_EXAMPLE")"
  if [ "$commented" = "yes" ]; then
    pass "AC-4: $ENV_EXAMPLE explains GAMEFLIX_JOBS_ENABLED in a comment above it"
  else
    fail "AC-4: $ENV_EXAMPLE explains GAMEFLIX_JOBS_ENABLED in a comment above it"
  fi
  if grep -Eq '^[[:space:]]*"GAMEFLIX_JOBS_ENABLED=' "$MAKE_ENV"; then
    fail "AC-4: $MAKE_ENV does not write GAMEFLIX_JOBS_ENABLED (A-1)"
  else
    pass "AC-4: $MAKE_ENV does not write GAMEFLIX_JOBS_ENABLED (A-1)"
  fi
}

check_properties_comments() {
  local module file comment
  for module in auth-service subscription-service; do
    file="$module/src/main/resources/application.properties"
    # The comment lines directly above gameflix.jobs.enabled (the setting's own comment block).
    comment="$(awk '
      /^#/ { block = block $0 "\n"; next }
      /^gameflix\.jobs\.enabled=/ { printf "%s", block; exit }
      { block = "" }
    ' "$file")"
    if printf '%s' "$comment" | grep -Fq 'GAMEFLIX_JOBS_ENABLED' \
      && printf '%s' "$comment" | grep -Fq 'compose.yaml'; then
      pass "AC-4: the comment above gameflix.jobs.enabled in $file names GAMEFLIX_JOBS_ENABLED and compose.yaml"
    else
      fail "AC-4: the comment above gameflix.jobs.enabled in $file names GAMEFLIX_JOBS_ENABLED and compose.yaml"
    fi
    if grep -Fq 'can switch them off in Compose as well' "$file"; then
      fail "AC-4: $file no longer says \"can switch them off in Compose as well\""
    else
      pass "AC-4: $file no longer says \"can switch them off in Compose as well\""
    fi
  done
}

check_live_jobs_switch() {
  local service value
  for service in auth-service subscription-service; do
    if ! command -v docker >/dev/null 2>&1 || ! service_running "$service"; then
      skip "AC-4 live: $service is not running"
      continue
    fi
    value="$(docker compose exec -T "$service" printenv GAMEFLIX_JOBS_ENABLED 2>/dev/null | tr -d '\r')"
    if [ "$value" = "true" ]; then
      pass "AC-4 live: $service sees GAMEFLIX_JOBS_ENABLED=true"
    else
      fail "AC-4 live: $service sees GAMEFLIX_JOBS_ENABLED=true (got \"$value\"; not deployed yet?)"
    fi
  done
}

# --- AC-5: the new measurement ------------------------------------------------------------
check_evidence() {
  if [ ! -f "$EVIDENCE" ]; then
    fail "AC-5: $EVIDENCE exists"
    return
  fi
  pass "AC-5: $EVIDENCE exists"
  local count
  count="$(grep -Ec '(PASS|MISS)[[:space:]]*$' "$EVIDENCE")"
  if [ "$count" -eq 5 ]; then
    pass "AC-5: $EVIDENCE has exactly five lines ending PASS or MISS"
  else
    fail "AC-5: $EVIDENCE has exactly five lines ending PASS or MISS (found $count)"
  fi
}

# Prints the measured value of the evidence line for a threshold: the p95 column for a p95
# threshold, the p99 column for p99 (LoadCheck prints "... p95 ms  p99 ms  threshold  result").
evidence_value() {
  local threshold="$1" which
  which="$(printf '%s' "$threshold" | awk '{print $1}')"
  grep -E '(PASS|MISS)[[:space:]]*$' "$EVIDENCE" | grep -E -- "$(threshold_regex "$threshold")" | head -n 1 \
    | awk -v which="$which" '{
        for (i = 1; i <= NF; i++) {
          if ($i == which && $(i + 1) == "<") {
            if (which == "p95") print $(i - 2); else print $(i - 1)
            exit
          }
        }
      }'
}

# Prints the run 29 section of PERFORMANCE.md: from the first heading naming "run 29" to the next
# heading of the same or a higher level.
run29_section() {
  awk '
    /^#+ / {
      level = length($1)
      if (inside && level <= start) { exit }
      if (!inside && tolower($0) ~ /run 29/) { inside = 1; start = level }
    }
    inside { print }
  ' "$REPORT"
}

check_report() {
  local section
  section="$(run29_section)"
  if [ -z "$section" ]; then
    fail "AC-5: $REPORT has a section headed with \"run 29\""
    fail "AC-5: the run 29 section has a row per threshold (section missing)"
    return
  fi
  pass "AC-5: $REPORT has a section headed with \"run 29\""
  local entry threshold old regex n row rest doc_verdict ev_verdict ev_value
  for entry in "${TARGETS[@]}"; do
    threshold="${entry%%|*}"
    old="${entry#*|}"
    regex="$(threshold_regex "$threshold")"
    n="$(printf '%s\n' "$section" | grep -E '^[[:space:]]*\|' | grep -Ec -- "$regex")"
    if [ "$n" -ne 1 ]; then
      fail "AC-5: the run 29 section has one table row for \"$threshold\" (found $n)"
      continue
    fi
    row="$(printf '%s\n' "$section" | grep -E '^[[:space:]]*\|' | grep -E -- "$regex")"
    # Take the threshold text out, then the run 27 value once; a number must be left (the new one).
    rest="$(printf '%s\n' "$row" | sed -E "s/$(threshold_core "$threshold")//")"
    if printf '%s\n' "$rest" | has_number "$old"; then
      pass "AC-5: the \"$threshold\" row shows the run 27 value $old"
    else
      fail "AC-5: the \"$threshold\" row shows the run 27 value $old"
    fi
    rest="$(printf '%s\n' "$rest" | sed -E "s/(^|[^0-9])$old([^0-9]|$)/\1\2/")"
    if printf '%s\n' "$rest" | grep -q '[0-9]'; then
      pass "AC-5: the \"$threshold\" row also has a new value"
    else
      fail "AC-5: the \"$threshold\" row also has a new value"
    fi
    if [ ! -f "$EVIDENCE" ]; then
      fail "AC-5: the \"$threshold\" row matches $EVIDENCE (evidence missing)"
      continue
    fi
    ev_value="$(evidence_value "$threshold")"
    if [ -n "$ev_value" ] && printf '%s\n' "$row" | has_number "$ev_value"; then
      pass "AC-5: the \"$threshold\" row has the measured value $ev_value from $EVIDENCE"
    else
      fail "AC-5: the \"$threshold\" row has the measured value from $EVIDENCE (evidence: ${ev_value:-none})"
    fi
    # The new verdict is the last PASS or MISS in the row (the run 27 one, if shown, comes first).
    doc_verdict="$(printf '%s\n' "$row" | verdict_of)"
    ev_verdict="$(grep -E '(PASS|MISS)[[:space:]]*$' "$EVIDENCE" | grep -E -- "$regex" | verdict_of)"
    if [ -n "$doc_verdict" ] && [ "$doc_verdict" = "$ev_verdict" ]; then
      pass "AC-5: the \"$threshold\" verdict ($doc_verdict) matches $EVIDENCE"
    else
      fail "AC-5: the \"$threshold\" verdict matches $EVIDENCE (report: ${doc_verdict:-none}, evidence: ${ev_verdict:-none})"
    fi
  done
}

# --- AC-6: the specification and the limitations ------------------------------------------
check_spec() {
  local section
  section="$(awk '
    /^### 6\.4 / { inside = 1; print; next }
    inside && /^##+ / { exit }
    inside { print }
  ' "$SPEC")"
  if [ -z "$section" ]; then
    fail "AC-6: $SPEC has section 6.4"
    return
  fi
  if printf '%s\n' "$section" | grep -Fq 'D-113'; then
    pass "AC-6: $SPEC 6.4 names D-113"
  else
    fail "AC-6: $SPEC 6.4 names D-113"
  fi
  if printf '%s\n' "$section" | grep -Fiq 'lowest'; then
    pass "AC-6: $SPEC 6.4 says the score is the lowest level any word needed"
  else
    fail "AC-6: $SPEC 6.4 says the score is the lowest level any word needed"
  fi
  if grep -F 'embr was' "$LIMITS" | grep -Fq 'finds nothing'; then
    fail "AC-6: $LIMITS no longer says \"embr was\" finds nothing"
  else
    pass "AC-6: $LIMITS no longer says \"embr was\" finds nothing"
  fi
}

# --- AC-7: the records --------------------------------------------------------------------
check_records() {
  local id row
  for id in D-111 D-112 D-113; do
    row="$(grep -E "^\|[[:space:]]*$id[[:space:]]*\|" "$DECISIONS")"
    if [ -z "$row" ]; then
      fail "AC-7: $DECISIONS has $id"
    elif printf '%s\n' "$row" | grep -Fq -- "$PROPOSER"; then
      pass "AC-7: $DECISIONS has $id, \"$PROPOSER\""
    else
      fail "AC-7: $DECISIONS $id says \"$PROPOSER\""
    fi
  done
  if grep -Eq '^\|[[:space:]]*29[[:space:]]*\|[[:space:]]*29-follow-ups[[:space:]]*\|' "$BACKLOG"; then
    pass "AC-7: $BACKLOG has a row for 29-follow-ups"
  else
    fail "AC-7: $BACKLOG has a row for 29-follow-ups"
  fi
}

check_flow
check_migration_file
check_committed_migrations
check_schema_doc
check_live_indexes
check_compose
check_env_example
check_properties_comments
check_live_jobs_switch
check_evidence
check_report
check_spec
check_records

echo "TOTAL: $PASSED passed, $FAILED failed, $SKIPPED skipped"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
