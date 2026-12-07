#!/usr/bin/env bash
# Acceptance tests for run 01-safety-net (see spec.md in this folder, AC-1 to AC-10).
# Prints one PASS / FAIL / SKIP line per criterion, then a total. Exits 1 if any FAIL.
# Uses only bash, git, grep, docker and curl. Run from anywhere inside the repository.

# Run every check from the repository root so relative paths work.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)"
cd "$REPO_ROOT" || exit 1

PRE_RUN_COMMIT="8556170"
FLOW_CHECK="scripts/flow-check.sh"
PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0

# Record and print one result line.
pass() { echo "PASS $1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail() { echo "FAIL $1"; FAIL_COUNT=$((FAIL_COUNT + 1)); }
skip() { echo "SKIP $1"; SKIP_COUNT=$((SKIP_COUNT + 1)); }

# AC-1: tag v1.0-demo exists on origin and points to the pre-run commit 8556170.
check_ac1() {
    local refs peeled target
    refs="$(git ls-remote --tags origin 'v1.0-demo' 'v1.0-demo^{}' 2>/dev/null)"
    if [ -z "$refs" ]; then
        fail "AC-1: tag v1.0-demo not found on origin"
        return
    fi
    # An annotated tag has a peeled ^{} line naming the commit; a lightweight tag does not.
    peeled="$(echo "$refs" | grep 'refs/tags/v1.0-demo^{}$' | cut -f1)"
    if [ -n "$peeled" ]; then
        target="$peeled"
    else
        target="$(echo "$refs" | grep 'refs/tags/v1.0-demo$' | cut -f1)"
    fi
    case "$target" in
        "$PRE_RUN_COMMIT"*) pass "AC-1: origin tag v1.0-demo -> $target" ;;
        *) fail "AC-1: origin tag v1.0-demo -> $target, expected $PRE_RUN_COMMIT..." ;;
    esac
}

# AC-2: flow-check.sh exists, is executable, uses WEB_BASE_URL (default localhost:8081), no python/jq/node/ruby/perl.
check_ac2() {
    if [ ! -f "$FLOW_CHECK" ]; then
        fail "AC-2: $FLOW_CHECK does not exist"
        return
    fi
    if [ ! -x "$FLOW_CHECK" ]; then
        fail "AC-2: $FLOW_CHECK is not executable"
        return
    fi
    if ! grep -q 'WEB_BASE_URL' "$FLOW_CHECK"; then
        fail "AC-2: $FLOW_CHECK does not read WEB_BASE_URL"
        return
    fi
    if ! grep -q 'WEB_BASE_URL:-http://localhost:8081' "$FLOW_CHECK"; then
        fail "AC-2: WEB_BASE_URL default is not http://localhost:8081"
        return
    fi
    # Look for the forbidden tools as words, ignoring comment lines.
    local forbidden
    forbidden="$(grep -v '^[[:space:]]*#' "$FLOW_CHECK" | grep -Ew 'python[0-9.]*|jq|node|ruby|perl' | head -1)"
    if [ -n "$forbidden" ]; then
        fail "AC-2: forbidden tool used: $forbidden"
        return
    fi
    pass "AC-2: $FLOW_CHECK is executable, uses WEB_BASE_URL (default http://localhost:8081), bash+curl only"
}

# AC-3: covered by flow-check.sh's own checks (proved through AC-4).
check_ac3() {
    skip "AC-3: covered by flow-check.sh's own checks"
}

# AC-4: flow-check.sh against the healthy stack exits 0 with >= 34 PASS lines and no FAIL lines.
check_ac4() {
    if [ ! -x "$FLOW_CHECK" ]; then
        fail "AC-4: $FLOW_CHECK missing or not executable"
        return
    fi
    local output status passes fails
    output="$("$FLOW_CHECK" 2>&1)"
    status=$?
    passes="$(echo "$output" | grep -c '^PASS')"
    fails="$(echo "$output" | grep -c '^FAIL')"
    if [ "$status" -eq 0 ] && [ "$passes" -ge 34 ] && [ "$fails" -eq 0 ]; then
        pass "AC-4: exit 0, $passes PASS lines, 0 FAIL lines"
    else
        fail "AC-4: exit $status, $passes PASS lines (need >= 34), $fails FAIL lines (need 0)"
    fi
}

# Bring catalog-service back and wait until Docker reports it healthy (up to 120 s).
restart_catalog() {
    docker compose start catalog-service >/dev/null 2>&1
    local waited=0
    while [ "$waited" -lt 120 ]; do
        if [ "$(docker compose ps --format '{{.Health}}' catalog-service 2>/dev/null)" = "healthy" ]; then
            return 0
        fi
        sleep 2
        waited=$((waited + 2))
    done
    echo "WARNING: catalog-service not healthy after 120 s" >&2
    return 1
}

# AC-5: with catalog-service stopped, flow-check.sh exits non-zero and prints at least one FAIL line.
check_ac5() {
    if [ ! -x "$FLOW_CHECK" ]; then
        fail "AC-5: $FLOW_CHECK missing or not executable (service not stopped)"
        return
    fi
    # Always restart the service, even if this script is interrupted.
    trap 'restart_catalog' EXIT
    trap 'restart_catalog; exit 130' INT TERM
    docker compose stop catalog-service >/dev/null 2>&1
    local output status fails
    output="$("$FLOW_CHECK" 2>&1)"
    status=$?
    fails="$(echo "$output" | grep -c '^FAIL')"
    restart_catalog
    trap - EXIT INT TERM
    if [ "$status" -ne 0 ] && [ "$fails" -ge 1 ]; then
        pass "AC-5: with catalog-service stopped: exit $status, $fails FAIL lines"
    else
        fail "AC-5: with catalog-service stopped: exit $status, $fails FAIL lines (need non-zero and >= 1)"
    fi
}

# AC-6: checked by scripts/verify.sh (too slow to run here).
check_ac6() {
    skip "AC-6: checked by scripts/verify.sh"
}

# AC-7: DECISION_LOG.md has 10 rows D-70..D-79 and rows D-65..D-69.
check_ac7() {
    local count missing="" n
    count="$(grep -c '^| D-7[0-9]' DECISION_LOG.md)"
    for n in 65 66 67 68 69; do
        if ! grep -q "^| D-$n |" DECISION_LOG.md; then
            missing="$missing D-$n"
        fi
    done
    if [ "$count" -eq 10 ] && [ -z "$missing" ]; then
        pass "AC-7: DECISION_LOG.md has 10 D-7x rows and D-65 to D-69"
    else
        fail "AC-7: D-7x rows = $count (need 10); missing:${missing:- none}"
    fi
}

# AC-8: docs/STATUS.md has a Fallback heading with both fallback commands.
check_ac8() {
    local file="docs/STATUS.md" problems=""
    grep -Eq '^#+ .*Fallback' "$file" || problems="$problems no-Fallback-heading"
    grep -qF 'git checkout v1.0-demo' "$file" || problems="$problems no-'git checkout v1.0-demo'"
    grep -qF 'scripts/demo-reset.sh' "$file" || problems="$problems no-'scripts/demo-reset.sh'"
    if [ -z "$problems" ]; then
        pass "AC-8: docs/STATUS.md has Fallback section with both commands"
    else
        fail "AC-8: docs/STATUS.md:$problems"
    fi
}

# AC-9: PROMPT_JOURNAL.md records the kickoff prompt P-05.
check_ac9() {
    if grep -qF 'P-05' PROMPT_JOURNAL.md; then
        pass "AC-9: PROMPT_JOURNAL.md contains P-05"
    else
        fail "AC-9: PROMPT_JOURNAL.md does not contain P-05"
    fi
}

# AC-10: no committed or uncommitted change touches src/, compose.yaml, .github/ or pom.xml.
check_ac10() {
    local changed bad
    # Committed changes since the pre-run commit, then working-tree changes (rename targets included).
    changed="$(git diff --name-only "$PRE_RUN_COMMIT"...HEAD)
$(git status --porcelain | cut -c4- | sed 's/.* -> //')"
    bad="$(echo "$changed" | grep -E '(^|/)src/|^compose\.yaml$|^\.github/|(^|/)pom\.xml$' | sort -u | tr '\n' ' ')"
    if [ -z "$bad" ]; then
        pass "AC-10: no application, test, Compose or CI file changed"
    else
        fail "AC-10: out-of-scope files changed: $bad"
    fi
}

check_ac1
check_ac2
check_ac3
check_ac4
check_ac5
check_ac6
check_ac7
check_ac8
check_ac9
check_ac10

echo "TOTAL: $PASS_COUNT passed, $FAIL_COUNT failed, $SKIP_COUNT skipped"
if [ "$FAIL_COUNT" -gt 0 ]; then
    exit 1
fi
exit 0
