#!/usr/bin/env bash
# =====================================================================
# End-to-end flow check for GameFlix (work/active/01-safety-net, SPEC-R2 section 10).
#
# Drives the web frontend the way a browser would: curl with a cookie jar
# and "Accept: text/html". It repeats the phase 4 checks of
# docs/evidence/phase-4.txt: register, sign in, browse, filter, open a game,
# subscribe (Premium monthly, acknowledgement, simulated Pay), play, the
# denial messages, end a session, the error pages, sign out.
#
#   scripts/flow-check.sh                      against http://localhost:8081
#   WEB_BASE_URL=http://host:port scripts/flow-check.sh
#
# Prints one PASS or FAIL line per check and a total; exits 1 if any check
# failed. It only reads and creates data through the pages; it leaves the
# stack running. Once (run 19) it pauses this project's catalog-service for a few
# seconds to prove the access-rules cache, and always resumes it, also if the
# script is interrupted. Later runs ADD checks here and never remove one.
# Uses only bash, curl and standard text tools (sed, grep, tr).
#
# Rate limits (run 08, D-87): one run posts the registration form 3 times (a field error, a
# success, a duplicate) and signs in about 5 times from one address, so the frontend needs RATE_LIMIT_REGISTER_PER_IP and RATE_LIMIT_LOGIN_PER_IP well above
# the SRS values (3 and 30) when the check runs several times an hour; scripts/make-env.sh writes
# 100 for RATE_LIMIT_REGISTER_PER_IP, RATE_LIMIT_LOGIN_PER_IP and RATE_LIMIT_LOGIN_PER_ACCOUNT.
# =====================================================================
set -uo pipefail

BASE="${WEB_BASE_URL:-http://localhost:8081}"
# The three services, called directly by a few checks (run 03 and later).
AUTH_URL="${AUTH_BASE_URL:-http://localhost:8080}"
CATALOG_URL="${CATALOG_BASE_URL:-http://localhost:8082}"
SUBSCRIPTION_URL="${SUBSCRIPTION_BASE_URL:-http://localhost:8083}"
# A new account each run, so the script can be rerun: flow_<timestamp>.
STAMP="$(date +%s)"
USERNAME="flow_${STAMP}"
EMAIL="flow_${STAMP}@example.com"
# 12 characters, the minimum password length.
PASSWORD="flowcheck123"
JAR="$(mktemp)"
# A second cookie jar for the administrator's own sign-in (run 20).
ADMIN_JAR="$(mktemp)"
# A third jar for a user who never buys a plan (run 21: the override check).
FREE_JAR="$(mktemp)"
# Set by the administrator checks, read by check_admin_audit (run 22).
ADMIN_GAME_ID=""
FREE_USER_ID=""
PASSED=0
FAILED=0
# Set while check_rules_cache has paused catalog-service, so the exit trap resumes it even if the
# script is interrupted at that moment (run 19 review).
CATALOG_PAUSED=0
on_exit() {
  rm -f "$JAR" "$ADMIN_JAR" "$FREE_JAR"
  if [ "$CATALOG_PAUSED" = "1" ]; then
    (cd "$(dirname "$0")/.." && docker compose unpause catalog-service) > /dev/null 2>&1
  fi
}
trap on_exit EXIT INT TERM

# ------------------------------------------------------------------ helpers

# Prints a PASS line and counts it.
pass() {
  echo "PASS $1"
  PASSED=$((PASSED + 1))
}

# Prints a FAIL line and counts it.
fail() {
  echo "FAIL $1"
  FAILED=$((FAILED + 1))
}

# GET or POST a page with the cookie jar, like a browser; prints the HTML.
page() {
  curl -s --max-time 20 -H 'Accept: text/html' -b "$JAR" -c "$JAR" "$@"
}

# Prints only the status code and the redirect target ("302 -> http://...").
status_of() {
  curl -s --max-time 20 -o /dev/null -H 'Accept: text/html' -b "$JAR" -c "$JAR" \
    -w '%{http_code} -> %{redirect_url}' "$@"
}

# Turns HTML into plain text: tags removed, the entities Thymeleaf writes decoded.
text_of() {
  sed -e 's/<[^>]*>/ /g' -e "s/&#39;/'/g" -e 's/&amp;/\&/g' -e 's/&quot;/"/g' | tr -s ' \n\t' ' '
}

# PASS when the text contains the expected words, FAIL otherwise.
expect_text() {
  local name="$1" haystack="$2" needle="$3"
  # A here-string (<<<), not "printf | grep -q": grep -q stops reading at the first match, and
  # with pipefail a long page then makes printf fail and the check FAIL wrongly (run 32 review).
  if grep -qF -- "$needle" <<< "$haystack"; then
    pass "$name: found \"$needle\""
  else
    fail "$name: missing \"$needle\""
  fi
}

# PASS when the text matches an extended regular expression (for counts such as "10 games").
expect_match() {
  local name="$1" haystack="$2" pattern="$3"
  # Here-string for the same reason as in expect_text.
  if grep -qE -- "$pattern" <<< "$haystack"; then
    pass "$name: matched /$pattern/"
  else
    fail "$name: did not match /$pattern/"
  fi
}

# PASS when a status line ("302 -> URL") starts with the expected code and contains the target.
expect_status() {
  local name="$1" actual="$2" code="$3" target="$4"
  if [[ "$actual" == "$code"* && "$actual" == *"$target"* ]]; then
    pass "$name: $actual"
  else
    fail "$name: expected $code to $target, got \"$actual\""
  fi
}

# PASS when a status line is exactly the expected code and redirect URL.
expect_exact_status() {
  local name="$1" actual="$2" expected="$3"
  if [ "$actual" = "$expected" ]; then
    pass "$name: $actual"
  else
    fail "$name: expected \"$expected\", got \"$actual\""
  fi
}

# Finds a plan's id on the plans page by its name: the hidden planId input in the
# form whose button says "Choose <name>" (ids are not hard-coded).
plan_id() {
  local name="$1"
  page "$BASE/plans" | tr -d '\n' | awk -v RS='<form' -v want="Choose $name<" 'index($0, want) { print }' \
    | grep -o 'name="planId" value="[0-9]*"' | head -1 | grep -o '[0-9]*'
}

# Finds a game's id on the home page by its title (ids are not hard-coded).
game_id() {
  local title="$1"
  page "$BASE/?q=$(printf '%s' "$title" | sed 's/ /+/g')" \
    | grep -o "href=\"/games/[0-9]*\">$title<" | head -1 | sed -E 's/.*games\/([0-9]+).*/\1/'
}

# Polls a page until its text contains the words, for at most about 60 seconds (the scheduled
# job runs every GAMEFLIX_JOBS_INTERVAL_SECONDS; make-env.sh sets 5 locally). Prints the last text.
wait_for_text() {
  local url="$1" needle="$2" text tries
  for tries in $(seq 1 30); do
    text="$(page "$url" | text_of)"
    if printf '%s' "$text" | grep -qF -- "$needle"; then
      break
    fi
    sleep 2
  done
  printf '%s' "$text"
}

# Ends every active session on the account page, so a later play is not refused by the plan's
# session limit.
end_all_sessions() {
  local path
  for path in $(page "$BASE/account" | grep -o '/account/sessions/[0-9]*/end'); do
    status_of -X POST "$BASE$path" > /dev/null
  done
}

# ------------------------------------------------------------------ checks

# 1. Browse signed out: the grid, the "Leaving soon" badge, the game count.
check_browse() {
  local html
  html="$(page "$BASE/" | text_of)"
  expect_text "home grid" "$html" "Lantern Moth Puzzleworks"
  expect_match "game count" "$html" "[0-9]+ games"
  # Since run 31 the first page holds the 12 newest of 94 games and none of them is leaving
  # soon, so the badge is checked on a search that lists Ember Wastes Run (leaving in 7 days).
  # Same rule, same expected text (work/done/31-catalog-data/assumptions.md A-5).
  html="$(page "$BASE/?q=ember+wastes" | text_of)"
  expect_text "leaving soon badge" "$html" "Leaving soon"
  # Run 31 (D-115, D-120): the 100-game seed shows 94 visible games right after a reset; as
  # licences start and end over the following weeks the number moves a little, so any count from
  # 85 to 99 passes (a volume still holding release 2's 12 games fails: run demo-reset.sh). The
  # home page's rows endpoint names a featured game.
  local json
  json="$(curl -s --max-time 20 "$CATALOG_URL/api/v1/games?size=48")"
  expect_match "the 100-game seed is loaded (94 visible after a reset, size=48)" "$json" '"totalElements":(8[5-9]|9[0-9]),'
  # Only the start of the answer, where "featured" is: the check pipes the text into grep -q,
  # which stops at the first match, and under pipefail a long text then counts as a failure.
  json="$(curl -s --max-time 20 "$CATALOG_URL/api/v1/games/rows" | head -c 300)"
  expect_match "rows endpoint has a featured game" "$json" '"featured":\{"gameId":[0-9]+'
  # Run 32 (D-118): an imported cover and a generated one are served by the web frontend, and
  # the catalog's images point at them.
  local headers
  headers="$(curl -sI --max-time 20 "$BASE/covers/ember-wastes-run.jpg")"
  expect_match "imported cover served as JPEG" "$headers" '^HTTP/[0-9.]+ 200'
  expect_match "imported cover content type" "$headers" '[Cc]ontent-[Tt]ype: image/jpeg'
  headers="$(curl -sI --max-time 20 "$BASE/covers/generated/ember-wastes-run.svg")"
  expect_match "generated cover served as SVG" "$headers" '^HTTP/[0-9.]+ 200'
  expect_match "generated cover content type" "$headers" '[Cc]ontent-[Tt]ype: image/svg\+xml'
  html="$(page "$BASE/")"
  expect_text "catalog images come from /covers/" "$html" 'src="/covers/'
  # Run 33: the home page's rows and grid, and no hero on a search.
  expect_text "home row New on GameFlix" "$html" "New on GameFlix"
  expect_text "home row Last chance to play" "$html" "Last chance to play"
  expect_text "home grid heading All games" "$html" "All games"
  expect_text "home hero" "$html" 'class="gf-hero"'
  html="$(page "$BASE/?q=embr")"
  expect_text "search shows Ember Wastes Run" "$html" "Ember Wastes Run"
  # A filter view has no rows, so its cards are the grid's: 24 a page (run 33 review).
  local cards
  cards="$(page "$BASE/?tier=3" | grep -o 'class="gf-card"' | wc -l | tr -d ' ')"
  expect_match "the grid shows 24 games a page" "$cards" '^24$'
  if grep -qF -- 'class="gf-hero"' <<< "$html"; then
    fail "a search shows no hero"
  else
    pass "a search shows no hero"
  fi
}

# 2. Filters: genre and region together; the empty state with the active filters and Clear link.
check_filters() {
  local html
  html="$(page "$BASE/?genre=Puzzle&region=EU" | text_of)"
  expect_text "genre+region filter" "$html" "Quiet Harbor Lights"
  html="$(page "$BASE/?q=zzzz" | text_of)"
  expect_text "empty state" "$html" "No games matched"
  expect_text "active filter listed" "$html" "Search: zzzz"
  expect_text "clear filters link" "$html" "Clear filters"
  # Run 12: a typo still finds the game (edit distance 1 from "ember").
  html="$(page "$BASE/?q=embr" | text_of)"
  expect_text "typo-tolerant search" "$html" "Ember Wastes Run"
  # Run 29 (D-113): each word matches on its own, one by a typo and one by a word start.
  html="$(page "$BASE/?q=embr+was" | text_of)"
  expect_text "per-word search (typo + word start)" "$html" "Ember Wastes Run"
}

# 3. A game page while signed out names the plan and offers Register.
check_game_signed_out() {
  local html
  html="$(page "$BASE/games/$EMBER_ID" | text_of)"
  expect_text "game page signed out" "$html" "This game needs the Premium plan or higher."
  expect_text "register button" "$html" "Register"
}

# 4. Register: a field error from the 400, success, then the 409 for a taken email.
check_register() {
  local html result
  html="$(page --data-urlencode "username=$USERNAME" --data-urlencode "email=$EMAIL" \
    -d "password=short&region=EU" "$BASE/register" | text_of)"
  expect_text "register field error" "$html" "size must be between 12 and 64"
  result="$(status_of --data-urlencode "username=$USERNAME" --data-urlencode "email=$EMAIL" \
    -d "password=$PASSWORD&region=EU" "$BASE/register")"
  expect_status "register" "$result" "302" "/login?registered"
  html="$(page --data-urlencode "username=x${USERNAME}" --data-urlencode "email=$EMAIL" \
    -d "password=$PASSWORD&region=EU" "$BASE/register" | text_of)"
  expect_text "register 409 message" "$html" "Email already registered"
}

# 5. Sign in: the generic 401 message, then success with the HttpOnly SameSite=Strict cookie.
check_sign_in() {
  local html result headers
  html="$(page --data-urlencode "email=$EMAIL" -d "password=wrong-password-99" "$BASE/login" | text_of)"
  expect_text "generic login failure" "$html" "Invalid email or password"
  headers="$(curl -s --max-time 20 -o /dev/null -D - -b "$JAR" -c "$JAR" \
    --data-urlencode "email=$EMAIL" -d "password=$PASSWORD" "$BASE/login")"
  # The redirect after sign-in goes to the home page.
  result="$(printf '%s' "$headers" | tr -d '\r' | grep -i '^location:' | sed 's/^[Ll]ocation: *//')"
  expect_match "sign in redirects home" "$result" "^($BASE)?/$"
  expect_text "cookie is HttpOnly" "$headers" "HttpOnly"
  expect_text "cookie is SameSite=Strict" "$headers" "SameSite=Strict"
  html="$(page "$BASE/games/$EMBER_ID" | text_of)"
  expect_text "game page, no plan" "$html" "You do not have a plan yet."
}

# 6. Subscribe: prices in EUR, the exact acknowledgement text, the 400 when unticked,
#    the simulated payment page, Pay, and the account page afterwards.
check_subscribe() {
  local html result pay_url premium_id
  html="$(page "$BASE/plans" | text_of)"
  expect_text "plans in region currency" "$html" "14.99 EUR per month"
  premium_id="$(plan_id "Premium")"
  html="$(page "$BASE/checkout?planId=$premium_id&interval=MONTHLY" | text_of)"
  expect_text "acknowledgement text" "$html" "I request that GameFlix begin providing service immediately. I understand that I lose my 14-day right of withdrawal once the service begins."
  html="$(page -d "planId=$premium_id&interval=MONTHLY" "$BASE/checkout" | text_of)"
  expect_text "unticked acknowledgement refused" "$html" "You must accept the withdrawal acknowledgement"
  result="$(status_of -d "planId=$premium_id&interval=MONTHLY&withdrawalAcknowledged=true" "$BASE/checkout")"
  expect_status "checkout" "$result" "302" "/pay"
  pay_url="${result#*-> }"
  html="$(page "$pay_url" | text_of)"
  expect_text "simulated payment label" "$html" "Simulated payment. No card is charged."
  result="$(status_of -d "outcome=PAID" "$pay_url")"
  expect_status "pay" "$result" "302" "/account?paid"
  html="$(page "$BASE/account" | text_of)"
  expect_text "account plan" "$html" "Premium (MONTHLY, EUR)"
  expect_text "account region" "$html" "Region EU"
  expect_text "account username" "$html" "$USERNAME"
}

# 7. Game pages by plan: included (tier 2 on Premium) and upgrade (tier 3).
check_game_by_plan() {
  local html
  html="$(page "$BASE/games/$EMBER_ID" | text_of)"
  expect_text "plan covers tier" "$html" "Included in your plan"
  html="$(page "$BASE/games/$STARFALL_ID" | text_of)"
  expect_text "plan too low" "$html" "Upgrade to Ultimate to play"
  # Run 11: the seeded tier-3 game moves to tier 2 at midnight UTC ten days after the volume was
  # seeded. Catalog's own answer says which text the page must show: while the move is ahead,
  # "Moves to Premium on <its date>"; once it has happened, "Tier 2, included with Premium".
  # (A volume seeded before run 11 has no move at all: run scripts/demo-reset.sh once.)
  local hollow_id change_date expected
  hollow_id="$(game_id "Hollow Crown of Vael")"
  change_date="$(curl -s --max-time 20 "$CATALOG_URL/api/v1/games/$hollow_id" \
    | grep -o '"upcomingTierChange":{[^}]*}' | grep -o '"effectiveFrom":"[0-9-]*' | grep -o '[0-9-]*$')"
  if [ -n "$change_date" ]; then
    # 2026-12-17 -> "Dec 17, 2026" (the page's format, in UTC).
    expected="Moves to Premium on $(printf '%s' "$change_date" | awk -F- '{
      split("Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec", m, " ");
      printf "%s %d, %s", m[$2 + 0], $3 + 0, $1 }')"
  else
    expected="Tier 2, included with Premium"
  fi
  html="$(page "$BASE/games/$hollow_id" | text_of)"
  expect_text "scheduled tier change" "$html" "$expected"
}

# Run 34: the access explanation (GET /api/v1/access-check, Subscription) for the flow user, now on
# Premium: a tier-1 game is allowed, a tier-3 game reports TIER_TOO_LOW. The token is the
# gf_token cookie in the jar (column 7 of curl's cookie file); nothing is played.
check_access_check() {
  local token json
  token="$(awk '$6 == "gf_token" {print $7}' "$JAR" | tail -1)"
  if [ -z "$token" ]; then
    fail "access check: no gf_token cookie in the jar (signed out or expired?)"
    return
  fi
  json="$(curl -s --max-time 20 -H "Authorization: Bearer $token" "$SUBSCRIPTION_URL/api/v1/access-check?gameId=$LANTERN_ID")"
  expect_text "access check: tier-1 game allowed on Premium" "$json" '"allowed":true'
  json="$(curl -s --max-time 20 -H "Authorization: Bearer $token" "$SUBSCRIPTION_URL/api/v1/access-check?gameId=$STARFALL_ID")"
  expect_text "access check: tier-3 game reports TIER_TOO_LOW" "$json" '"reasonCode":"TIER_TOO_LOW"'
  expect_text "access check lists the five conditions" "$json" '"key":"SESSIONS"'
  # Run 35: the game page shows the same explanation as a checklist.
  local html
  html="$(page "$BASE/games/$EMBER_ID" | text_of)"
  expect_text "game page checklist heading" "$html" "Your access"
  expect_text "game page checklist plan line" "$html" "Premium covers this game"
}

# 8. Play: two grants (Premium allows 2), then the SESSION_LIMIT, TIER_TOO_LOW and
#    REGION_BLOCKED messages with the links that fit them.
check_play() {
  local html
  html="$(page -X POST "$BASE/play/$EMBER_ID" | text_of)"
  expect_text "play granted" "$html" "Now playing Ember Wastes Run"
  expect_text "end session button" "$html" "End session"
  html="$(page -X POST "$BASE/play/$LANTERN_ID" | text_of)"
  expect_text "play tier-1 game" "$html" "Now playing Lantern Moth Puzzleworks"
  html="$(page -X POST "$BASE/play/$VELOCITY_ID" | text_of)"
  expect_text "session limit message" "$html" "Your plan allows 2 people playing at once. End another session to continue."
  expect_text "session limit link" "$html" "Go to your account to end a session"
  html="$(page -X POST "$BASE/play/$STARFALL_ID" | text_of)"
  expect_text "tier too low message" "$html" "This game is included with Ultimate. Upgrade to play."
  expect_text "plans link" "$html" "See the plans"
  html="$(page -X POST "$BASE/play/$CLOCKWORK_ID" | text_of)"
  expect_text "region blocked message" "$html" "This game isn't available in your region."
}

# Run 18: a heartbeat for a running session goes through the frontend and is answered with the
# new last-seen time; the play was recorded, so the game is on the profile's /history.
check_heartbeat_and_history() {
  local html session_id body
  # check_play left two sessions running (Premium's limit), so start from none.
  end_all_sessions
  html="$(page -X POST "$BASE/play/$EMBER_ID")"
  expect_text "playing page loads the heartbeat script" "$html" "/js/heartbeat.js"
  session_id="$(printf '%s' "$html" | grep -o 'data-session-id="[0-9]*"' | head -1 | grep -o '[0-9]*')"
  body="$(curl -s --max-time 20 -b "$JAR" -c "$JAR" -X POST "$BASE/play/sessions/$session_id/heartbeat")"
  expect_text "heartbeat answered" "$body" "lastSeenAt"
  html="$(page "$BASE/history" | text_of)"
  expect_text "played game on the history page" "$html" "Ember Wastes Run"
}

# Run 19: the access-rules cache. Play a game (its rules are cached for 60 seconds), pause this
# project's catalog-service, play the same game again at once (granted from the cache), then
# resume the service and check that it answers. Only this project's own Compose service is touched.
check_rules_cache() {
  local html code
  end_all_sessions
  html="$(page -X POST "$BASE/play/$LANTERN_ID" | text_of)"
  expect_text "play caches the rules" "$html" "Now playing Lantern Moth Puzzleworks"
  # Pause (not stop) the container: Catalog answers nothing while paused, but keeps its address and
  # running state, so nothing has to restart afterwards (run 20: a restart left Auth unable to reach
  # Catalog for a while).
  CATALOG_PAUSED=1
  (cd "$(dirname "$0")/.." && docker compose pause catalog-service) > /dev/null 2>&1
  # Prove Catalog is really unreachable before trusting the next play: no answer within 3 seconds.
  code="$(curl -s -o /dev/null --max-time 3 -w '%{http_code}' "$CATALOG_URL/actuator/health")"
  if [ "$code" = "000" ]; then
    pass "catalog-service paused for the cache check"
    html="$(page -X POST "$BASE/play/$LANTERN_ID" | text_of)"
    expect_text "play with Catalog unreachable (rules from the cache)" "$html" "Now playing Lantern Moth Puzzleworks"
  else
    fail "catalog-service paused for the cache check (it still answers $code)"
  fi
  (cd "$(dirname "$0")/.." && docker compose unpause catalog-service) > /dev/null 2>&1
  CATALOG_PAUSED=0
  code="$(curl -s -o /dev/null --max-time 10 -w '%{http_code}' "$CATALOG_URL/actuator/health")"
  expect_exact_status "catalog-service answers again" "$code" "200"
  end_all_sessions
}

# 9. End a session from the account page's table.
check_end_session() {
  local html end_path result
  html="$(page "$BASE/account")"
  expect_text "sessions table" "$(printf '%s' "$html" | text_of)" "Ember Wastes Run"
  end_path="$(printf '%s' "$html" | grep -o '/account/sessions/[0-9]*/end' | head -1)"
  result="$(status_of -X POST "$BASE$end_path")"
  expect_status "end session" "$result" "302" "/account?ended"
}

# 10. Errors: sign-in needed, an invalid token (cookie cleared, /login?expired),
#     an unknown game, an unknown page.
check_errors() {
  local result headers html
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code} -> %{redirect_url}' "$BASE/account")"
  expect_status "account needs sign-in" "$result" "302" "/login"
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code} -> %{redirect_url}' -b 'gf_token=not.a.valid-token' "$BASE/account")"
  expect_status "invalid token redirects" "$result" "302" "/login?expired"
  headers="$(curl -s --max-time 20 -o /dev/null -D - -b 'gf_token=not.a.valid-token' "$BASE/account")"
  expect_text "invalid token clears cookie" "$headers" "Max-Age=0"
  html="$(curl -s --max-time 20 -H 'Accept: text/html' "$BASE/games/999999" | text_of)"
  expect_text "unknown game page" "$html" "We could not find that page."
  html="$(curl -s --max-time 20 -H 'Accept: text/html' "$BASE/no-such-page" | text_of)"
  expect_text "unknown URL page" "$html" "Something went wrong. Please try again."
}

# 11. Sign out: the cookie is gone and the navigation offers "Sign in" again.
check_sign_out() {
  local result html
  result="$(status_of -X POST "$BASE/logout")"
  expect_exact_status "sign out" "$result" "302 -> $BASE/"
  html="$(page "$BASE/" | text_of)"
  expect_text "signed-out navigation" "$html" "Sign in"
}

# 12. Correlation id (run 03, SPEC-R2 3.2): each service echoes an X-Correlation-Id it is sent,
#     and makes up its own (a UUID) when none is sent.
check_correlation() {
  local name url headers echoed
  for name in auth catalog subscription; do
    case "$name" in
      auth) url="$AUTH_URL/actuator/health" ;;
      catalog) url="$CATALOG_URL/api/v1/genres" ;;
      subscription) url="$SUBSCRIPTION_URL/api/v1/plans" ;;
    esac
    headers="$(curl -s --max-time 20 -o /dev/null -D - -H "X-Correlation-Id: flowcheck-$STAMP" "$url" | tr -d '\r')"
    expect_text "$name echoes correlation id" "$headers" "X-Correlation-Id: flowcheck-$STAMP"
    headers="$(curl -s --max-time 20 -o /dev/null -D - "$url" | tr -d '\r')"
    echoed="$(printf '%s' "$headers" | grep -i '^x-correlation-id:' | sed 's/^[^:]*: *//')"
    expect_match "$name creates correlation id" "$echoed" "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"
    # Regression (run 03 review): a header of only commas must not break the request.
    expect_text "$name survives X-Forwarded-For of commas" \
      "$(curl -s --max-time 20 -o /dev/null -w '%{http_code}' -H 'X-Forwarded-For: ,' "$url")" "200"
  done
}

# 13. Refresh (run 06, SPEC-R2 8.1): when the access cookie gf_token is gone but gf_refresh is
#     still there, the next page gets new tokens and the user stays signed in.
check_refresh() {
  local html jar_without_access
  expect_text "refresh cookie set at sign-in" "$(cat "$JAR")" "gf_refresh"
  # Remove the access cookie from the jar, as if its 14 minutes had passed.
  jar_without_access="$(mktemp)"
  grep -v 'gf_token' "$JAR" > "$jar_without_access"
  cp "$jar_without_access" "$JAR"
  rm -f "$jar_without_access"
  html="$(page "$BASE/account" | text_of)"
  expect_text "account page after access cookie expired" "$html" "$USERNAME"
  expect_text "new access cookie issued" "$(cat "$JAR")" "gf_token"
}

# 14. Marketing consent (run 07, SPEC-R2 4.5): off after registration; the account page's
#     Privacy button turns it on and off again.
check_consent() {
  local html result
  html="$(page "$BASE/account" | text_of)"
  expect_text "consent off after registration" "$html" "You do not receive GameFlix news and offers."
  result="$(status_of -d "granted=true" "$BASE/account/marketing-consent")"
  expect_status "consent turned on" "$result" "302" "/account?consentSaved"
  html="$(page "$BASE/account" | text_of)"
  expect_text "consent shown as on" "$html" "You receive GameFlix news and offers."
  result="$(status_of -d "granted=false" "$BASE/account/marketing-consent")"
  expect_status "consent turned off" "$result" "302" "/account?consentSaved"
  html="$(page "$BASE/account" | text_of)"
  expect_text "consent shown as off" "$html" "You do not receive GameFlix news and offers."
}

# 15. Password change (run 07, SPEC-R2 4.3): signs the browser out; the old password no longer
#     works and the new one does.
check_password_change() {
  local html result new_password
  new_password="flowcheck-new-pass"
  result="$(status_of -d "currentPassword=wrong-password-99&newPassword=$new_password" "$BASE/account/password")"
  expect_status "wrong current password refused" "$result" "302" "/account?passwordError=current"
  result="$(status_of -d "currentPassword=$PASSWORD&newPassword=$new_password" "$BASE/account/password")"
  expect_status "password changed" "$result" "302" "/login?passwordChanged"
  result="$(status_of "$BASE/account")"
  expect_status "signed out after password change" "$result" "302" "/login"
  html="$(page --data-urlencode "email=$EMAIL" -d "password=$PASSWORD" "$BASE/login" | text_of)"
  expect_text "old password no longer works" "$html" "Invalid email or password"
  result="$(status_of --data-urlencode "email=$EMAIL" -d "password=$new_password" "$BASE/login")"
  expect_exact_status "new password signs in" "$result" "302 -> $BASE/"
  html="$(page "$BASE/account" | text_of)"
  expect_text "account page with the new password" "$html" "$USERNAME"
}

# Run 10: a second profile, the "Who's playing?" picker after sign-in, selecting it, deleting it.
check_profiles() {
  local html result kid_id password
  # The password set by check_password_change, which runs just before.
  password="flowcheck-new-pass"
  html="$(page "$BASE/account/profiles" | text_of)"
  expect_text "profiles page lists the first profile" "$html" "$USERNAME"
  result="$(status_of -d "name=Kid&avatarId=avatar-3" "$BASE/account/profiles")"
  expect_status "second profile created" "$result" "302" "/account/profiles?created"
  # Sign out and in again: with two profiles, sign-in leads to the picker.
  status_of -X POST "$BASE/logout" > /dev/null
  result="$(status_of --data-urlencode "email=$EMAIL" -d "password=$password" "$BASE/login")"
  expect_exact_status "sign in with two profiles goes to the picker" "$result" "302 -> $BASE/profiles"
  html="$(page "$BASE/profiles")"
  expect_text "picker heading" "$(printf '%s' "$html" | text_of)" "Who's playing?"
  # Kid's id: the select form whose button contains "Kid".
  kid_id="$(printf '%s' "$html" | tr -d '\n' | awk -v RS='<form' 'index($0, ">Kid<") { print }' \
    | grep -o '/profiles/[0-9]*/select' | head -1 | grep -o '[0-9]*')"
  result="$(status_of -X POST "$BASE/profiles/$kid_id/select")"
  expect_exact_status "select Kid" "$result" "302 -> $BASE/"
  # Only the <header> (the navigation), so "Kid" elsewhere on the page cannot count.
  html="$(page "$BASE/" | tr -d '\n' | sed -e 's/.*<header//' -e 's/<\/header>.*//' | text_of)"
  expect_text "navigation shows the selected profile" "$html" "Kid"
  expect_text "navigation offers switching" "$html" "Switch profile"
  html="$(page "$BASE/account/profiles/$kid_id/delete" | text_of)"
  expect_text "delete confirmation" "$html" "This also deletes Kid's favorites and play history."
  result="$(status_of -X POST "$BASE/account/profiles/$kid_id/delete")"
  # Kid is the profile in use, so after deleting it the user chooses again.
  expect_exact_status "Kid deleted, back to the picker" "$result" "302 -> $BASE/profiles"
  # The raw HTML: Kid's forms (their URLs contain Kid's id) must be gone.
  html="$(page "$BASE/account/profiles")"
  if [ -z "$kid_id" ] || printf '%s' "$html" | grep -qF -- "/profiles/$kid_id/"; then
    fail "Kid no longer listed"
  else
    pass "Kid no longer listed"
  fi
}

# Run 13: favorite a game, see it on /favorites, remove it (the account has one profile, which
# the sign-in token already carries).
check_favorites() {
  local html result
  html="$(page "$BASE/" | text_of)"
  expect_text "favorite button on the catalog" "$html" "Add to favorites"
  result="$(status_of -d "returnTo=/" "$BASE/favorites/$EMBER_ID")"
  expect_exact_status "favorite added" "$result" "302 -> $BASE/"
  html="$(page "$BASE/favorites" | text_of)"
  expect_text "favorites page lists the game" "$html" "Ember Wastes Run"
  result="$(status_of -d "returnTo=/favorites" "$BASE/favorites/$EMBER_ID/remove")"
  expect_exact_status "favorite removed" "$result" "302 -> $BASE/favorites"
  html="$(page "$BASE/favorites" | text_of)"
  expect_text "favorites page empty again" "$html" "No favorites yet."
}

# Run 14: the profile's play history page renders (Subscription records plays from run 18), and a
# search that finds nothing offers popular games.
check_history_and_popular() {
  local html result
  # 200 itself proves the page rendered (no redirect to /login or /profiles).
  result="$(status_of "$BASE/history")"
  expect_exact_status "history page" "$result" "200 -> "
  html="$(page "$BASE/?q=xyz" | text_of)"
  expect_text "no results offer popular games" "$html" "Popular on GameFlix"
}

# Run 16: renewal with a failing (simulated) payment method → GRACE with a banner and play still
# allowed; after the grace period → PAST_DUE and play denied; paying again → ACTIVE and play works.
# scripts/demo-time-travel.sh moves the dates; the LifecycleJob applies them.
check_renewal_and_grace() {
  local html result
  result="$(status_of -d "failing=true" "$BASE/account/payment-method")"
  expect_status "payment method set to failing" "$result" "302" "/account?paymentMethodSaved"
  "$(dirname "$0")/demo-time-travel.sh" "$USERNAME" renew-due > /dev/null
  html="$(wait_for_text "$BASE/" "Your last payment failed")"
  expect_text "grace banner" "$html" "Your last payment failed. Your access ends on"
  end_all_sessions
  html="$(page -X POST "$BASE/play/$LANTERN_ID" | text_of)"
  expect_text "still playing during grace" "$html" "Now playing Lantern Moth Puzzleworks"
  "$(dirname "$0")/demo-time-travel.sh" "$USERNAME" grace-over > /dev/null
  html="$(wait_for_text "$BASE/account" "PAST_DUE")"
  expect_text "past due after grace" "$html" "PAST_DUE"
  html="$(page -X POST "$BASE/play/$EMBER_ID" | text_of)"
  expect_text "play denied when past due" "$html" "Subscribe to play this game."
  html="$(page "$BASE/account/payment" | text_of)"
  expect_text "update payment page" "$html" "Update payment"
  result="$(status_of -d "outcome=PAID" "$BASE/account/payment")"
  expect_exact_status "payment recovered" "$result" "302 -> $BASE/account?recovered"
  end_all_sessions
  html="$(page -X POST "$BASE/play/$EMBER_ID" | text_of)"
  expect_text "playing again after paying" "$html" "Now playing Ember Wastes Run"
}

# Run 17: upgrade Premium to Ultimate now (a prorated, simulated charge), then play a tier-3 game.
check_upgrade() {
  local html result ultimate_path
  html="$(page "$BASE/plans")"
  expect_text "plans page marks the current plan" "$(printf '%s' "$html" | text_of)" "Current plan"
  # The link to Ultimate's upgrade page (ids are not hard-coded).
  ultimate_path="$(printf '%s' "$html" | tr -d '\n' | grep -o 'href="/plans/[0-9]*/upgrade"[^>]*>[^<]*Upgrade to Ultimate' \
    | head -1 | grep -o '/plans/[0-9]*/upgrade')"
  html="$(page "$BASE$ultimate_path" | text_of)"
  expect_text "upgrade page shows the prorated amount" "$html" "now for the rest of this period"
  result="$(status_of -d "outcome=PAID" "$BASE$ultimate_path")"
  expect_exact_status "upgrade paid" "$result" "302 -> $BASE/account?upgraded"
  end_all_sessions
  html="$(page -X POST "$BASE/play/$STARFALL_ID" | text_of)"
  expect_text "tier-3 game plays after the upgrade" "$html" "Now playing Starfall Cartographers"
}

# Run 15: cancel at the end of the period. The confirmation names the date access ends; after
# canceling, the plan is CANCELED but a game can still be played until then.
check_cancel() {
  local html result
  html="$(page "$BASE/account/cancel" | text_of)"
  expect_text "cancel confirmation" "$html" "You keep access until"
  result="$(status_of -X POST "$BASE/account/cancel")"
  expect_exact_status "plan canceled" "$result" "302 -> $BASE/account?canceled"
  html="$(page "$BASE/account" | text_of)"
  expect_text "account shows the canceled plan" "$html" "CANCELED"
  expect_text "billing history" "$html" "INITIAL"
  html="$(page -X POST "$BASE/play/$LANTERN_ID" | text_of)"
  expect_text "still playing after canceling" "$html" "Now playing Lantern Moth Puzzleworks"
}

# Run 20: the administrator creates a game (DRAFT), publishes it, finds it in the public catalog,
# then archives it. The administrator's email and password come from the environment or from .env
# (read here, never printed).
check_admin_catalog() {
  local admin_email admin_password result game_path game_link title slug html entry_id
  admin_email="${ADMIN_EMAIL:-$(grep '^ADMIN_EMAIL=' "$(dirname "$0")/../.env" 2>/dev/null | cut -d= -f2-)}"
  admin_password="${ADMIN_PASSWORD:-$(grep '^ADMIN_PASSWORD=' "$(dirname "$0")/../.env" 2>/dev/null | cut -d= -f2-)}"
  title="Flow Game $STAMP"
  slug="flow-game-$STAMP"
  # SECURITY: the password goes to curl on its standard input ("password@-"), not on its command
  # line, so it never shows in the process list (run 20 review). printf is a shell built-in.
  result="$(printf '%s' "$admin_password" | curl -s --max-time 20 -o /dev/null -w '%{http_code} -> %{redirect_url}' \
    -b "$ADMIN_JAR" -c "$ADMIN_JAR" --data-urlencode "email=$admin_email" --data-urlencode "password@-" "$BASE/login")"
  expect_status "administrator signs in" "$result" "302" "$BASE/"
  # Create: the answer redirects to the new game's admin page, whose path carries its id.
  result="$(curl -s --max-time 20 -o /dev/null -w '%{redirect_url}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" \
    --data-urlencode "title=$title" -d "slug=$slug" --data-urlencode "shortDescription=A game made by the flow check." \
    --data-urlencode "longDescription=A game made by the flow check, archived again at once." \
    --data-urlencode "publisher=Flow Check" --data-urlencode "developer=Flow Check" -d "releaseDate=2026-12-01" \
    --data-urlencode "coverImage=https://placehold.co/400x225?text=Flow" -d "genres=Puzzle" -d "permittedRegions=US" \
    -d "permittedRegions=EU" -d "permittedRegions=UK" -d "licenseStart=2026-01-01T00:00" -d "licenseEnd=2030-01-01T00:00" \
    -d "initialTier=1" "$BASE/admin/games")"
  game_path="$(printf '%s' "$result" | grep -o '/admin/games/[0-9]*')"
  # Kept for check_admin_audit (run 22): this run's own game.
  ADMIN_GAME_ID="${game_path##*/}"
  expect_match "administrator creates a game" "$game_path" '^/admin/games/[0-9]+$'
  # Without a game the remaining steps would only prove that nothing exists (run 20 review).
  if [ -z "$game_path" ]; then
    fail "administrator catalog steps skipped (no game was created)"
    return
  fi
  # The public catalog is checked for a link to the game's own page (/games/{id}): the search
  # text itself is repeated on the page ("Search: Flow Game ..."), so the title alone proves nothing.
  game_link="href=\"/games/${game_path##*/}\""
  html="$(page "$BASE/?q=$(printf '%s' "$title" | sed 's/ /+/g')")"
  if printf '%s' "$html" | grep -qF -- "$game_link"; then
    fail "a new game is DRAFT, not public"
  else
    pass "a new game is DRAFT, not public"
  fi
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" -d "status=PUBLISHED" "$BASE$game_path/status")"
  expect_exact_status "administrator publishes the game" "$result" "302"
  html="$(page "$BASE/?q=$(printf '%s' "$title" | sed 's/ /+/g')")"
  expect_text "published game in the public catalog" "$html" "$game_link"
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" -d "status=ARCHIVED" "$BASE$game_path/status")"
  expect_exact_status "administrator archives the game" "$result" "302"
  html="$(page "$BASE/?q=$(printf '%s' "$title" | sed 's/ /+/g')")"
  if printf '%s' "$html" | grep -qF -- "$game_link"; then
    fail "archived game gone from the public catalog"
  else
    pass "archived game gone from the public catalog"
  fi
  # Tier schedule (run 20 review): add a future tier change, remove it, and read the game's page
  # again (a new request, so from the database) to prove the row is really gone.
  result="$(curl -s --max-time 20 -o /dev/null -w '%{redirect_url}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" \
    -d "tierRank=3" -d "effectiveFrom=2031-01-01T00:00" "$BASE$game_path/tier-schedule")"
  expect_match "administrator adds a future tier change" "$result" 'tierAdded'
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE$game_path")"
  entry_id="$(printf '%s' "$html" | grep -o '/admin/tier-schedule/[0-9]*/delete' | head -1 | grep -o '[0-9][0-9]*')"
  expect_match "the future tier change is on the game's page" "$entry_id" '^[0-9]+$'
  result="$(curl -s --max-time 20 -o /dev/null -w '%{redirect_url}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" \
    -d "gameId=${game_path##*/}" "$BASE/admin/tier-schedule/$entry_id/delete")"
  expect_match "administrator removes the tier change" "$result" 'tierDeleted'
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE$game_path")"
  if [ -n "$entry_id" ] && ! printf '%s' "$html" | grep -qF -- "/admin/tier-schedule/$entry_id/"; then
    pass "removed tier change is gone from the schedule"
  else
    fail "removed tier change is gone from the schedule"
  fi
}

# Run 21: an administrator grants an entitlement override. A new user without any plan cannot play
# the tier-3 game; the administrator finds the user, creates an override for that game, and the user
# plays it. The expiry shown on the account page must be exactly the UTC moment typed (run 19
# review: the Instant <-> DATETIME round trip). Runs after check_admin_catalog (admin signed in).
check_admin_override() {
  local free_user free_email result html account_path free_page path
  free_user="free_${STAMP}"
  free_email="free_${STAMP}@example.com"
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code} -> %{redirect_url}' -b "$FREE_JAR" -c "$FREE_JAR" \
    --data-urlencode "username=$free_user" --data-urlencode "email=$free_email" \
    -d "password=$PASSWORD&region=US" "$BASE/register")"
  expect_status "user without a plan registers" "$result" "302" "/login?registered"
  result="$(curl -s --max-time 20 -o /dev/null -w '%{http_code} -> %{redirect_url}' -b "$FREE_JAR" -c "$FREE_JAR" \
    --data-urlencode "email=$free_email" -d "password=$PASSWORD" "$BASE/login")"
  expect_status "user without a plan signs in" "$result" "302" "$BASE/"
  # The refusal itself must be on the page (run 21 review): a failed sign-in or a missing game id
  # would also lack "Now playing", so that alone proves nothing.
  free_page="$(curl -s --max-time 20 -H 'Accept: text/html' -b "$FREE_JAR" -c "$FREE_JAR" -X POST "$BASE/play/$STARFALL_ID" | text_of)"
  expect_text "no plan, no override: tier-3 game refused" "$free_page" "Subscribe to play this game."
  # The administrator searches by username; the result links to the account's page.
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE/admin/accounts?query=$free_user")"
  account_path="$(printf '%s' "$html" | grep -o '/admin/accounts/[0-9]*' | head -1)"
  # Kept for check_admin_audit (run 22): this run's user without a plan.
  FREE_USER_ID="${account_path##*/}"
  expect_match "administrator finds the user" "$account_path" '^/admin/accounts/[0-9]+$'
  if [ -z "$account_path" ]; then
    fail "override steps skipped (user not found)"
    return
  fi
  result="$(curl -s --max-time 20 -o /dev/null -w '%{redirect_url}' -b "$ADMIN_JAR" -c "$ADMIN_JAR" \
    -d "gameId=$STARFALL_ID" --data-urlencode "reason=Flow check goodwill" -d "expiresAt=2031-06-15T12:30" \
    "$BASE$account_path/overrides")"
  expect_match "administrator creates an override" "$result" 'overrideCreated'
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE$account_path" | text_of)"
  expect_text "override expiry shown as typed (UTC)" "$html" "2031-06-15T12:30"
  free_page="$(curl -s --max-time 20 -H 'Accept: text/html' -b "$FREE_JAR" -c "$FREE_JAR" -X POST "$BASE/play/$STARFALL_ID" | text_of)"
  expect_text "user without a plan plays through the override" "$free_page" "Now playing Starfall Cartographers"
  # Leave no session open: end it from the user's account page.
  for path in $(curl -s --max-time 20 -H 'Accept: text/html' -b "$FREE_JAR" -c "$FREE_JAR" "$BASE/account" \
      | grep -o '/account/sessions/[0-9]*/end'); do
    curl -s --max-time 20 -o /dev/null -b "$FREE_JAR" -c "$FREE_JAR" -X POST "$BASE$path"
  done
}

# Run 22: the administrator's audit page shows what the administrator steps just did, from two
# services: Catalog's GAME_CREATED (check_admin_catalog) and Subscription's OVERRIDE_CREATED
# (check_admin_override). Both are among the newest rows, so the first page holds them.
check_admin_audit() {
  local html
  # This run's rows, not ones left by an earlier run (run 22 review): the action next to this run's
  # game id, and the override's after-value naming this run's user.
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE/admin/audit" | text_of)"
  expect_text "audit page shows this run's GAME_CREATED (Catalog)" "$html" "GAME_CREATED GAME $ADMIN_GAME_ID "
  expect_text "audit page shows this run's OVERRIDE_CREATED (Subscription)" "$html" "\"userId\":$FREE_USER_ID,"
  # The Auth-only view must really be the audit page with Auth rows and nothing missing, before
  # the absence of Subscription's action means anything.
  html="$(curl -s --max-time 20 -b "$ADMIN_JAR" -c "$ADMIN_JAR" "$BASE/admin/audit?service=auth")"
  if printf '%s' "$html" | grep -qF '<td>Auth</td>' && ! printf '%s' "$html" | grep -qF 'could not be reached' \
      && ! printf '%s' "$html" | grep -qF 'OVERRIDE_CREATED'; then
    pass "audit filter shows Auth rows only"
  else
    fail "audit filter shows Auth rows only"
  fi
}

# Run 23: data export. The account page's "Download my data" shows a one-time link; the first
# download is the JSON file with this user's account in it, the second is refused with 410.
check_data_export() {
  local html link code
  html="$(page -X POST "$BASE/account/export")"
  link="$(printf '%s' "$html" | grep -o 'href="/exports/[A-Za-z0-9_-]*"' | head -1 | sed 's/^href="//; s/"$//')"
  expect_match "export link shown once" "$link" '^/exports/[A-Za-z0-9_-]{43}$'
  expect_text "export page says the link works once" "$(printf '%s' "$html" | text_of)" "This link works once."
  if [ -z "$link" ]; then
    fail "export download steps skipped (no link)"
    return
  fi
  html="$(curl -s --max-time 20 -D - "$BASE$link")"
  expect_text "export downloads as gameflix-export.json" "$html" 'filename="gameflix-export.json"'
  expect_text "export holds this user's account" "$html" "\"username\":\"$USERNAME\""
  code="$(curl -s --max-time 20 -o /dev/null -w '%{http_code}' "$BASE$link")"
  expect_exact_status "the same link a second time" "$code" "410"
}

# Run 24: account deletion and recovery for the flow user (its plan was canceled by check_cancel,
# so deletion is allowed). The recovery code is shown once; sign-in is refused while the account is
# pending deletion; the code restores it; the user signs in again (the later checks need that).
check_account_deletion() {
  local html code result password
  # The password set by check_password_change.
  password="flowcheck-new-pass"
  html="$(page --data-urlencode "password=$password" --data-urlencode "confirmUsername=$USERNAME" "$BASE/account/delete" | text_of)"
  expect_text "deletion shows the save-this-code sentence" "$html" "Save this code. It is the only way to restore your account within 14 days."
  code="$(printf '%s' "$html" | grep -oE '[A-HJ-NP-Z2-9]{5}(-[A-HJ-NP-Z2-9]{5}){3}' | head -1)"
  expect_match "recovery code shown once" "$code" '^[A-HJ-NP-Z2-9]{5}(-[A-HJ-NP-Z2-9]{5}){3}$'
  html="$(page --data-urlencode "email=$EMAIL" --data-urlencode "password=$password" "$BASE/login" | text_of)"
  expect_text "deleted account cannot sign in" "$html" "Invalid email or password"
  result="$(status_of --data-urlencode "username=$USERNAME" --data-urlencode "recoveryCode=$code" "$BASE/account/recover")"
  expect_status "recovery code restores the account" "$result" "302" "/login?recovered"
  result="$(status_of --data-urlencode "email=$EMAIL" --data-urlencode "password=$password" "$BASE/login")"
  # Exactly the home page: a redirect to /profiles or /login would not be a successful sign-in.
  expect_exact_status "restored account signs in" "$result" "302 -> $BASE/"
}

# 0. Look up the seeded games by title, for the checks below. If the catalog cannot be
#    reached the ids are empty, this check fails, and so do the checks that need them.
check_seed_lookup() {
  EMBER_ID="$(game_id "Ember Wastes Run")"
  STARFALL_ID="$(game_id "Starfall Cartographers")"
  LANTERN_ID="$(game_id "Lantern Moth Puzzleworks")"
  VELOCITY_ID="$(game_id "Velocity Pebble Rally")"
  CLOCKWORK_ID="$(game_id "Clockwork Greenhouse")"
  if [ -n "$EMBER_ID" ] && [ -n "$STARFALL_ID" ] && [ -n "$LANTERN_ID" ] && [ -n "$VELOCITY_ID" ] && [ -n "$CLOCKWORK_ID" ]; then
    pass "seeded games found on the catalog page"
  else
    fail "seeded games found on the catalog page (catalog unreachable or seeds missing)"
  fi
}

# ------------------------------------------------------------------ run 26: accessibility gate
# The gate (scripts/a11y-gate.sh) fails on a saved scan with a serious violation and passes one
# with only moderate and minor findings. It needs no stack: it reads the committed fixtures.
check_a11y_gate() {
  local root
  root="$(cd "$(dirname "$0")/.." && pwd)"
  local output code
  output="$("$root/scripts/a11y-gate.sh" "$root/docs/evidence/a11y/serious-fixture.json" 2>&1)"
  code=$?
  if [ "$code" = "1" ] && echo "$output" | grep -q "image-alt (critical) on /"; then
    pass "a11y gate: serious fixture exits 1 and names image-alt (critical) on /"
  else
    fail "a11y gate: serious fixture gave exit $code"
  fi
  "$root/scripts/a11y-gate.sh" "$root/docs/evidence/a11y/moderate-fixture.json" > /dev/null 2>&1
  code=$?
  if [ "$code" = "0" ]; then
    pass "a11y gate: moderate-only fixture exits 0"
  else
    fail "a11y gate: moderate-only fixture gave exit $code"
  fi
}

# ------------------------------------------------------------------ run

echo "Flow check against $BASE as $USERNAME"

check_seed_lookup
check_browse
check_filters
check_game_signed_out
check_register
check_sign_in
check_subscribe
check_game_by_plan
check_access_check
check_play
check_heartbeat_and_history
check_end_session
check_rules_cache
check_favorites
check_history_and_popular
check_renewal_and_grace
check_upgrade
check_cancel
check_refresh
check_consent
check_password_change
check_profiles
# Before check_sign_out: the export needs the flow user signed in.
check_data_export
check_account_deletion
check_errors
check_sign_out
check_correlation
check_admin_catalog
check_admin_override
check_admin_audit
check_a11y_gate

echo "TOTAL: $PASSED passed, $FAILED failed"
if [ "$FAILED" -gt 0 ]; then
  exit 1
fi
exit 0
