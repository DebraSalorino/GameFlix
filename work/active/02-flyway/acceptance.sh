#!/usr/bin/env bash
# Acceptance tests for run 02-flyway (see spec.md in this folder, AC-1 to AC-10).
# Prints one PASS / FAIL / SKIP line per check, then a total. Exits 1 if any FAIL.
# Uses only bash, grep, sed, diff, git and docker. Run from anywhere inside the repository.
# Never prints environment variables or .env.

# Run every check from the repository root so relative paths work.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)"
cd "$REPO_ROOT" || exit 1

API_MODULES="auth-service catalog-service subscription-service"
PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0

# Record and print one result line.
pass() { echo "PASS $1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail() { echo "FAIL $1"; FAIL_COUNT=$((FAIL_COUNT + 1)); }
skip() { echo "SKIP $1"; SKIP_COUNT=$((SKIP_COUNT + 1)); }

# Print the <dependency> block (one per line group) that names the given artifactId in a pom.
dependency_block() {
    local pom="$1" artifact="$2"
    sed -n '/<dependency>/,/<\/dependency>/{
        /<dependency>/h
        /<dependency>/!H
        /<\/dependency>/{
            x
            /<artifactId>'"$artifact"'<\/artifactId>/p
        }
    }' "$pom"
}

# AC-1: the three API poms depend on spring-boot-starter-flyway and org.flywaydb:flyway-mysql without a version; web-frontend does not.
check_ac1() {
    local module pom block problems=""
    for module in $API_MODULES; do
        pom="$module/pom.xml"
        block="$(dependency_block "$pom" 'spring-boot-starter-flyway')"
        if [ -z "$block" ]; then
            problems="$problems $module:no-starter-flyway"
        elif echo "$block" | grep -q '<version>'; then
            problems="$problems $module:starter-flyway-has-version"
        fi
        block="$(dependency_block "$pom" 'flyway-mysql')"
        if [ -z "$block" ]; then
            problems="$problems $module:no-flyway-mysql"
        else
            if ! echo "$block" | grep -q '<groupId>org.flywaydb</groupId>'; then
                problems="$problems $module:flyway-mysql-wrong-groupId"
            fi
            if echo "$block" | grep -q '<version>'; then
                problems="$problems $module:flyway-mysql-has-version"
            fi
        fi
    done
    if grep -qE 'spring-boot-starter-flyway|flyway-mysql' web-frontend/pom.xml; then
        problems="$problems web-frontend:has-flyway"
    fi
    if [ -z "$problems" ]; then
        pass "AC-1: Flyway starter and flyway-mysql (no version) in the three API poms, not in web-frontend"
    else
        fail "AC-1:$problems"
    fi
}

# Print the CREATE TABLE statements of a SQL file, normalized: no comment or blank lines, no trailing ';' or whitespace.
normalized_tables() {
    sed -e '/^[[:space:]]*--/d' \
        -e 's/[[:space:];]*$//' \
        -e '/^$/d' "$1" \
        | sed -n '/^CREATE TABLE/,/^)/p'
}

# AC-2: each API module has db/migration/V1__init.sql whose CREATE TABLE statements equal its schema.sql (same order).
check_ac2() {
    local module migration schema problems=""
    for module in $API_MODULES; do
        migration="$module/src/main/resources/db/migration/V1__init.sql"
        schema="$module/schema.sql"
        if [ ! -f "$migration" ]; then
            problems="$problems $module:no-V1__init.sql"
            continue
        fi
        if [ ! -f "$schema" ]; then
            problems="$problems $module:no-schema.sql"
            continue
        fi
        if [ -z "$(normalized_tables "$migration")" ]; then
            problems="$problems $module:V1-has-no-CREATE-TABLE"
            continue
        fi
        if ! diff <(normalized_tables "$schema") <(normalized_tables "$migration") > /dev/null; then
            problems="$problems $module:V1-differs-from-schema.sql"
        fi
    done
    if [ -z "$problems" ]; then
        pass "AC-2: V1__init.sql equals schema.sql (normalized CREATE TABLE text) in all three modules"
    else
        fail "AC-2:$problems"
    fi
}

# AC-3: ddl-auto=validate, baseline-on-migrate=true, baseline-version=1, each after a comment; no ddl-auto=update; no create-drop in auth tests.
check_ac3() {
    local module props setting previous problems=""
    for module in $API_MODULES; do
        props="$module/src/main/resources/application.properties"
        for setting in 'spring.jpa.hibernate.ddl-auto=validate' \
                       'spring.flyway.baseline-on-migrate=true' \
                       'spring.flyway.baseline-version=1'; do
            if ! grep -qx "[[:space:]]*$setting[[:space:]]*" "$props"; then
                problems="$problems $module:missing-$setting"
                continue
            fi
            # The line just before the setting must be a comment.
            previous="$(grep -x -B1 "[[:space:]]*$setting[[:space:]]*" "$props" | head -1)"
            if ! echo "$previous" | grep -q '^[[:space:]]*#'; then
                problems="$problems $module:no-comment-before-$setting"
            fi
        done
    done
    if [ -n "$(grep -r "ddl-auto=update" */src/main 2>/dev/null)" ]; then
        problems="$problems ddl-auto=update-still-in-src/main"
    fi
    if grep -q 'create-drop' auth-service/src/test/resources/application-test.properties; then
        problems="$problems auth-test-profile-has-create-drop"
    fi
    if [ -z "$problems" ]; then
        pass "AC-3: validate + baseline settings with comments; no ddl-auto=update; no create-drop"
    else
        fail "AC-3:$problems"
    fi
}

# Run one read-only query as root inside this project's Compose MySQL; the password stays inside the container.
mysql_query() {
    docker compose exec -T mysql sh -c "MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -N -e '$1'" 2>/dev/null
}

# AC-4/AC-5: live database has flyway_schema_history version 1 successful in auth, catalog, subscription; >= 12 games; 3 plans.
check_ac5() {
    local schema row games plans problems=""
    if ! docker compose ps --status running --services 2>/dev/null | grep -qx 'mysql'; then
        fail "AC-4/AC-5: the Compose mysql service is not running"
        return
    fi
    for schema in auth catalog subscription; do
        row="$(mysql_query "SELECT version, success FROM $schema.flyway_schema_history WHERE version = \"1\"")"
        if [ "$row" != "$(printf '1\t1')" ]; then
            problems="$problems $schema:no-successful-version-1"
        fi
    done
    games="$(mysql_query 'SELECT COUNT(*) FROM catalog.game')"
    if ! [ "$games" -ge 12 ] 2>/dev/null; then
        problems="$problems catalog.game-count=${games:-none}"
    fi
    plans="$(mysql_query 'SELECT COUNT(*) FROM subscription.plan')"
    if [ "$plans" != "3" ]; then
        problems="$problems subscription.plan-count=${plans:-none}"
    fi
    if [ -z "$problems" ]; then
        pass "AC-4/AC-5: version 1 successful in all three schemas; $games games; $plans plans"
    else
        fail "AC-4/AC-5:$problems"
    fi
}

# AC-6: validation-failure transcript exists and names the three services, schema validation and a missing column; probe field removed.
check_ac6() {
    local evidence="docs/evidence/run-02-flyway-validation.txt" module problems=""
    if [ ! -f "$evidence" ]; then
        problems="$problems no-$evidence"
    else
        for module in $API_MODULES; do
            if ! grep -q "$module" "$evidence"; then
                problems="$problems transcript-missing-$module"
            fi
        done
        if ! grep -qiE 'schema-validation|schema validation' "$evidence"; then
            problems="$problems transcript-missing-schema-validation"
        fi
        if ! grep -qi 'missing column' "$evidence"; then
            problems="$problems transcript-missing-missing-column"
        fi
    fi
    if [ -n "$(git grep -n "flyway_probe" -- '*/src/main')" ]; then
        problems="$problems flyway_probe-still-in-src/main"
    fi
    if [ -z "$problems" ]; then
        pass "AC-6: validation transcript saved; flyway_probe removed"
    else
        fail "AC-6:$problems"
    fi
}

# AC-7: at least 54 @Test methods across the modules' test sources.
check_ac7() {
    local count
    count="$(grep -rhE '^\s*@Test\s*$' */src/test | wc -l | tr -d ' ')"
    if [ "$count" -ge 54 ]; then
        pass "AC-7: $count @Test methods (>= 54)"
    else
        fail "AC-7: only $count @Test methods, expected >= 54"
    fi
}

# AC-8: ADR-005 exists; ADR-004 superseded by ADR-005; ADR index mentions ADR-005; TD-01 marked repaid.
check_ac8() {
    local problems=""
    if [ ! -f docs/adr/ADR-005-flyway-migrations.md ]; then
        problems="$problems no-ADR-005"
    fi
    if ! grep -q 'Superseded by ADR-005' docs/adr/ADR-004-hibernate-schema-no-flyway.md; then
        problems="$problems ADR-004-not-superseded"
    fi
    if ! grep -q 'ADR-005' docs/adr/README.md; then
        problems="$problems ADR-index-missing-ADR-005"
    fi
    if ! grep '^| TD-01 ' docs/TECH_DEBT.md | grep -qi 'repaid'; then
        problems="$problems TD-01-not-repaid"
    fi
    if [ -z "$problems" ]; then
        pass "AC-8: ADR-005 added, ADR-004 superseded, index and TD-01 updated"
    else
        fail "AC-8:$problems"
    fi
}

# AC-9 and AC-10: checked elsewhere.
check_ac9_ac10() {
    skip "AC-9: scripts/verify.sh (full) is run separately"
    skip "AC-10: no schema change is covered by AC-2's equality and by scripts/verify.sh"
}

check_ac1
check_ac2
check_ac3
check_ac5
check_ac6
check_ac7
check_ac8
check_ac9_ac10

echo "TOTAL: $PASS_COUNT passed, $FAIL_COUNT failed, $SKIP_COUNT skipped"
if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
