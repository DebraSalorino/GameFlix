import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GameFlix load check: measures the running Compose stack against the SRS performance thresholds
 * and prints one PASS or MISS line per threshold (run 27-performance-check; docs/SPEC-R2.md
 * section 9.3; REQ-PRF-001 to 006). It reports; it does not enforce anything in CI.
 *
 * <p>How to run it, from the repository root, with the stack running
 * ({@code docker compose up -d --wait}):
 * <pre>
 *   java tools/LoadCheck.java
 *   java tools/LoadCheck.java &lt;web&gt; &lt;auth&gt; &lt;catalog&gt; &lt;subscription&gt;
 * </pre>
 * The four base URLs default to http://localhost:8081, :8080, :8082 and :8083. Java 21 or later
 * runs a single source file directly, so there is nothing to compile and no dependency: only
 * {@code java.net.http.HttpClient} and virtual threads.
 *
 * <p>What it does:
 * <ol>
 *   <li>Checks the percentile method on 1 to 100 (the 95th percentile must be 95).</li>
 *   <li>Checks that every service answers; if one does not, prints
 *       "GameFlix is not reachable at &lt;url&gt;" and exits 1 (no stack trace).</li>
 *   <li>Creates {@value #USERS} test users through Auth's API, signs each in and buys each the
 *       Essential plan with the simulated payment. These accounts stay in the database;
 *       {@code scripts/demo-reset.sh} removes them.</li>
 *   <li>For each of four targets in turn, {@value #USERS} virtual users send requests one after
 *       another for {@value #SECONDS_PER_TARGET} seconds, and every request's time is recorded:
 *       catalog search, the plans list, the home page and play requests.</li>
 *   <li>Prints, per target, the request count, the error count, the 95th and 99th percentile
 *       times and the threshold, ending PASS or MISS. A target with any error is a MISS.</li>
 * </ol>
 *
 * <p>Rate limits: the frontend limits registrations per address (RATE_LIMIT_REGISTER_PER_IP, 3 an
 * hour by default). This check registers its {@value #USERS} users through Auth's API
 * ({@code POST /api/auth/register}) directly, which that limit does not cover, so the limit need
 * not be raised. It would have to be raised (in .env; scripts/make-env.sh writes 100 locally) if
 * this file were changed to register through the frontend's /register page, which is limited.
 * The check exits 0 when it ran, whether the lines say PASS or MISS; it exits 1 only when it
 * could not run.
 */
public class LoadCheck {

    // Concurrent virtual users per target, and how long each target is driven (SPEC-R2 9.3).
    static final int USERS = 100;
    static final int SECONDS_PER_TARGET = 30;

    // The SRS thresholds in milliseconds (REQ-PRF-001 to 006, docs/KNOWN_LIMITATIONS.md).
    static final long ENTITLEMENT_P95_MS = 100;
    static final long ENTITLEMENT_P99_MS = 250;
    static final long SEARCH_P95_MS = 300;
    static final long API_P95_MS = 500;
    static final long PAGE_P95_MS = 1200;

    // The game every play request starts: a seeded, published tier-1 game the Essential plan covers.
    static final long GAME_ID = 1;
    // A password that meets the 12-character minimum; the accounts are throwaway test data.
    static final String PASSWORD = "loadcheck1234";

    // One HTTP client for every request. It keeps connections open and reuses them.
    static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    /**
     * One test user after setup: the access token used for play requests.
     *
     * @param accessToken the JWT from Auth's login, sent as "Authorization: Bearer ..."
     */
    record TestUser(String accessToken) {
    }

    /**
     * What one target measured: how many requests, how many failed, and each request's time.
     *
     * @param name          the label printed on the report line
     * @param requests      requests sent
     * @param errors        requests that failed (wrong status or no answer)
     * @param millisSorted  every request's time in milliseconds, sorted from fastest to slowest
     */
    record Measurement(String name, int requests, int errors, List<Long> millisSorted) {
    }

    /**
     * The result of one request: whether it succeeded and how long the measured part took.
     *
     * @param ok     true when the answer had the expected status
     * @param millis the measured time in milliseconds
     */
    record Outcome(boolean ok, long millis) {
    }

    /**
     * One kind of request a virtual user sends again and again.
     */
    interface Target {
        /**
         * Sends one request and reports it.
         *
         * @param userIndex which test user is sending (0 to USERS - 1)
         * @return whether it succeeded and the time of the part that is measured
         * @throws Exception when there was no answer at all (counted as an error)
         */
        Outcome send(int userIndex) throws Exception;
    }

    /**
     * A request whose whole duration is measured.
     */
    interface Request {
        /**
         * Sends the request and checks its status.
         *
         * @return true when the answer had the expected status
         * @throws Exception when there was no answer at all
         */
        boolean run() throws Exception;
    }

    /**
     * Runs the whole check.
     *
     * @param args optional base URLs: web, auth, catalog, subscription
     * @throws Exception only for a programming error; network problems are reported as text
     */
    public static void main(String[] args) throws Exception {
        String webUrl = argOrDefault(args, 0, "http://localhost:8081");
        String authUrl = argOrDefault(args, 1, "http://localhost:8080");
        String catalogUrl = argOrDefault(args, 2, "http://localhost:8082");
        String subscriptionUrl = argOrDefault(args, 3, "http://localhost:8083");

        // 1. The percentile method must be right before any number it produces is believed.
        if (!percentileSelfTestPasses()) {
            System.out.println("Percentile self-test failed: the 95th percentile of 1 to 100 is not 95.");
            System.exit(1);
        }
        System.out.println("Percentile self-test: the 95th percentile of 1 to 100 is 95. OK");

        // 2. Every service must answer before any load is sent. The frontend is checked first,
        // so a stopped stack gives the plain message the idea asks for.
        String[] urlsToCheck = {webUrl, authUrl, catalogUrl, subscriptionUrl};
        for (String url : urlsToCheck) {
            if (!reachable(url)) {
                System.out.println("GameFlix is not reachable at " + url);
                System.exit(1);
            }
        }

        // 3. Create the test users, each with a paid Essential plan.
        System.out.println("Creating " + USERS + " test users with the Essential plan ...");
        List<TestUser> users = createUsers(authUrl, subscriptionUrl);
        if (users == null) {
            // createUsers has already printed why.
            System.exit(1);
        }

        // 4. Drive each target in turn. The lambdas say what one request is.
        List<Measurement> results = new ArrayList<>();

        // Catalog search (REQ-PRF: catalog search p95 < 300 ms).
        String searchUrl = catalogUrl + "/api/v1/games?q=ember";
        results.add(drive("catalog search GET /api/v1/games?q=ember",
                userIndex -> timed(() -> get(searchUrl, null, "application/json") == 200)));

        // An ordinary API request: the plans list (p95 < 500 ms).
        String plansUrl = subscriptionUrl + "/api/v1/plans";
        results.add(drive("plans list GET /api/v1/plans",
                userIndex -> timed(() -> get(plansUrl, null, "application/json") == 200)));

        // A page: the home page as a signed-out browser sees it (p95 < 1200 ms).
        String homeUrl = webUrl + "/";
        results.add(drive("home page GET /",
                userIndex -> timed(() -> get(homeUrl, null, "text/html") == 200)));

        // Play: the entitlement check that starts a session (p95 < 100 ms, p99 < 250 ms).
        results.add(drive("play POST /api/v1/sessions",
                userIndex -> play(subscriptionUrl, users.get(userIndex))));

        // 5. The report.
        printReport(results);
        System.exit(0);
    }

    // ------------------------------------------------------------------ setup

    /**
     * Registers, signs in and subscribes {@value #USERS} users, all at the same time on virtual
     * threads.
     *
     * @param authUrl         Auth's base URL
     * @param subscriptionUrl Subscription's base URL
     * @return the users with their tokens, or null when any step failed (the reason is printed)
     * @throws InterruptedException if the program is stopped while waiting
     */
    static List<TestUser> createUsers(String authUrl, String subscriptionUrl) throws InterruptedException {
        // A different name every run, so the check can be run again without "already taken".
        long stamp = System.currentTimeMillis() / 1000;
        List<Future<TestUser>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < USERS; i++) {
                String username = "load_" + stamp + "_" + i;
                futures.add(executor.submit(() -> createUser(authUrl, subscriptionUrl, username)));
            }
        }

        // Closing the executor above waited for every task; now collect the results.
        List<TestUser> users = new ArrayList<>();
        for (Future<TestUser> future : futures) {
            try {
                users.add(future.get());
            } catch (Exception e) {
                System.out.println("Setup failed: " + rootMessage(e));
                return null;
            }
        }
        return users;
    }

    /**
     * Creates one user: register, sign in, check out the Essential plan monthly, then confirm the
     * simulated payment as PAID.
     *
     * @param authUrl         Auth's base URL
     * @param subscriptionUrl Subscription's base URL
     * @param username        a new username
     * @return the user with its access token
     * @throws Exception with a plain message when a step answers with an unexpected status
     */
    static TestUser createUser(String authUrl, String subscriptionUrl, String username) throws Exception {
        String email = username + "@example.com";

        // Register through Auth's API (not the frontend page, so the page's rate limit does not apply).
        String registerBody = "{\"username\":\"" + username + "\",\"email\":\"" + email
                + "\",\"password\":\"" + PASSWORD + "\",\"region\":\"US\"}";
        HttpResponse<String> registered = post(authUrl + "/api/auth/register", registerBody, null);
        requireStatus(registered, 201, "register " + username);

        // Sign in. With one profile, the token already carries it (REQ-ACC-040), so play works.
        String loginBody = "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}";
        HttpResponse<String> loggedIn = post(authUrl + "/api/auth/login", loginBody, null);
        requireStatus(loggedIn, 200, "sign in " + username);
        String token = jsonText(loggedIn.body(), "accessToken");
        // Play needs a profile in the token (409 "Choose a profile first" otherwise). The token's
        // middle part is Base64url JSON; it must name a profileId.
        String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]),
                StandardCharsets.UTF_8);
        if (!claims.contains("\"profileId\"")) {
            throw new IllegalStateException("the token for " + username + " carries no profileId");
        }

        // Check out plan 1 (Essential, tier 1), monthly, with the withdrawal acknowledgement.
        String checkoutBody = "{\"planId\":1,\"interval\":\"MONTHLY\",\"withdrawalAcknowledged\":true}";
        HttpResponse<String> checkout = post(subscriptionUrl + "/api/v1/subscriptions/checkout", checkoutBody, token);
        requireStatus(checkout, 201, "checkout for " + username);
        long subscriptionId = jsonNumber(checkout.body(), "subscriptionId");

        // Confirm the simulated payment (ADR-002), which makes the subscription ACTIVE.
        HttpResponse<String> paid = post(subscriptionUrl + "/api/v1/subscriptions/" + subscriptionId
                + "/payment-confirmation", "{\"outcome\":\"PAID\"}", token);
        requireStatus(paid, 200, "payment for " + username);

        return new TestUser(token);
    }

    // ------------------------------------------------------------------ driving the load

    /**
     * Runs one target: {@value #USERS} virtual threads each send requests back to back until
     * {@value #SECONDS_PER_TARGET} seconds have passed, and the time of every request is kept.
     *
     * @param name   the label for the report
     * @param target what one request is
     * @return the counts and the sorted times
     * @throws InterruptedException if the program is stopped while waiting
     */
    static Measurement drive(String name, Target target) throws InterruptedException {
        System.out.println("Driving " + name + " with " + USERS + " users for "
                + SECONDS_PER_TARGET + " s ...");
        long deadline = System.nanoTime() + Duration.ofSeconds(SECONDS_PER_TARGET).toNanos();

        // Virtual threads are cheap, so one thread per user is fine (Java 21). Each user keeps
        // its own list and count, so no locking is needed while measuring, and hands them back as
        // the result of its task.
        List<Future<UserResult>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < USERS; i++) {
                int userIndex = i;
                futures.add(executor.submit(() -> runOneUser(target, userIndex, deadline)));
            }
        }

        // Every user has finished (closing the executor waits). Future.get() hands over each
        // user's list safely to this thread; put all times in one sorted list.
        List<Long> allTimes = new ArrayList<>();
        int errors = 0;
        for (Future<UserResult> future : futures) {
            UserResult result;
            try {
                result = future.get();
            } catch (ExecutionException e) {
                // runOneUser catches every request failure itself, so this means a bug here.
                throw new IllegalStateException("a virtual user stopped: " + rootMessage(e));
            }
            allTimes.addAll(result.millis());
            errors += result.errors();
        }
        Collections.sort(allTimes);
        return new Measurement(name, allTimes.size(), errors, allTimes);
    }

    /**
     * What one virtual user measured during one target.
     *
     * @param millis every request's time in milliseconds
     * @param errors how many of those requests failed
     */
    record UserResult(List<Long> millis, int errors) {
    }

    /**
     * One virtual user: sends requests back to back until the deadline and records each one.
     *
     * @param target    what one request is
     * @param userIndex which test user is sending
     * @param deadline  System.nanoTime() value at which to stop
     * @return the user's times and error count
     */
    static UserResult runOneUser(Target target, int userIndex, long deadline) {
        List<Long> times = new ArrayList<>();
        int errors = 0;
        while (System.nanoTime() < deadline) {
            long start = System.nanoTime();
            Outcome outcome;
            try {
                outcome = target.send(userIndex);
            } catch (Exception e) {
                // No answer at all (timeout, connection refused): an error, timed from the start
                // of the attempt.
                outcome = new Outcome(false, (System.nanoTime() - start) / 1_000_000);
            }
            times.add(outcome.millis());
            if (!outcome.ok()) {
                errors++;
            }
        }
        return new UserResult(times, errors);
    }

    /**
     * Sends one request and measures all of it.
     *
     * @param request the request
     * @return its result and time
     * @throws Exception when there was no answer
     */
    static Outcome timed(Request request) throws Exception {
        long start = System.nanoTime();
        boolean ok = request.run();
        return new Outcome(ok, (System.nanoTime() - start) / 1_000_000);
    }

    /**
     * One play request: start a session, which is the entitlement check, and measure only that;
     * then end the session again (not measured), so the next start is not refused by the
     * Essential plan's limit of one session at a time.
     *
     * @param subscriptionUrl Subscription's base URL
     * @param user            the test user whose token is sent
     * @return ok when the session started (201) and was ended (204); the time of the start only
     * @throws Exception when there was no answer
     */
    static Outcome play(String subscriptionUrl, TestUser user) throws Exception {
        String body = "{\"gameId\":" + GAME_ID + ",\"device\":\"load-check\"}";

        // The measured part: POST /api/v1/sessions runs the five-condition access decision.
        long start = System.nanoTime();
        HttpResponse<String> started = post(subscriptionUrl + "/api/v1/sessions", body, user.accessToken());
        long millis = (System.nanoTime() - start) / 1_000_000;
        if (started.statusCode() != 201) {
            return new Outcome(false, millis);
        }

        // Not measured: end the session so the user may start the next one.
        // If ending fails, the play still counts as an error, but its time stays the start's.
        try {
            long sessionId = jsonNumber(started.body(), "sessionId");
            int ended = delete(subscriptionUrl + "/api/v1/sessions/" + sessionId, user.accessToken());
            return new Outcome(ended == 204, millis);
        } catch (Exception endFailed) {
            return new Outcome(false, millis);
        }
    }

    // ------------------------------------------------------------------ percentiles and report

    /**
     * The nearest-rank percentile: the smallest value that at least {@code percent} per cent of
     * the values are less than or equal to. For 1 to 100 the 95th percentile is the 95th value.
     *
     * @param sorted  the values, sorted from smallest to largest; must not be empty
     * @param percent the percentile wanted, for example 95
     * @return the value at rank ceil(percent / 100 * count)
     */
    static long percentile(List<Long> sorted, int percent) {
        // The rank counts from 1; list positions count from 0, hence "- 1".
        int rank = (int) Math.ceil(percent / 100.0 * sorted.size());
        if (rank < 1) {
            rank = 1;
        }
        return sorted.get(rank - 1);
    }

    /**
     * The start-up self-test of {@link #percentile}: the 95th percentile of 1 to 100 is 95 and
     * the 99th is 99 (idea.md "Done when" 5).
     *
     * @return true when both are right
     */
    static boolean percentileSelfTestPasses() {
        List<Long> oneToHundred = new ArrayList<>();
        for (long value = 1; value <= 100; value++) {
            oneToHundred.add(value);
        }
        return percentile(oneToHundred, 95) == 95 && percentile(oneToHundred, 99) == 99;
    }

    /**
     * Prints one line per threshold: target, requests, errors, measured percentile, threshold,
     * PASS or MISS. Play has two lines (p95 and p99).
     *
     * @param results search, plans, home page and play, in that order
     */
    static void printReport(List<Measurement> results) {
        System.out.println();
        System.out.println("Results (" + USERS + " concurrent users, " + SECONDS_PER_TARGET
                + " s per target; nearest-rank percentiles):");
        System.out.println(String.format("%-42s %9s %7s %9s %9s  %-16s %s",
                "target", "requests", "errors", "p95 ms", "p99 ms", "threshold", "result"));
        printLine(results.get(0), 95, SEARCH_P95_MS);
        printLine(results.get(1), 95, API_P95_MS);
        printLine(results.get(2), 95, PAGE_P95_MS);
        printLine(results.get(3), 95, ENTITLEMENT_P95_MS);
        printLine(results.get(3), 99, ENTITLEMENT_P99_MS);
    }

    /**
     * Prints one report line. A target with errors is a MISS whatever its times, because a fast
     * failure says nothing about the speed of the real work.
     *
     * @param measurement what was measured
     * @param percent     which percentile the threshold is about (95 or 99)
     * @param limitMillis the threshold: the percentile must be below it
     */
    static void printLine(Measurement measurement, int percent, long limitMillis) {
        if (measurement.requests() == 0) {
            System.out.println(String.format("%-42s %9d %7d %9s %9s  %-16s %s",
                    measurement.name(), 0, 0, "-", "-", "p" + percent + " < " + limitMillis + " ms", "MISS"));
            return;
        }
        long p95 = percentile(measurement.millisSorted(), 95);
        long p99 = percentile(measurement.millisSorted(), 99);
        long measured = percent == 95 ? p95 : p99;
        boolean pass = measured < limitMillis && measurement.errors() == 0;
        System.out.println(String.format("%-42s %9d %7d %9d %9d  %-16s %s",
                measurement.name(), measurement.requests(), measurement.errors(), p95, p99,
                "p" + percent + " < " + limitMillis + " ms", pass ? "PASS" : "MISS"));
    }

    // ------------------------------------------------------------------ HTTP helpers

    /**
     * Says whether something answers at a base URL (any HTTP status counts as an answer).
     *
     * @param baseUrl for example http://localhost:8081
     * @return false when the connection is refused or times out
     */
    static boolean reachable(String baseUrl) {
        try {
            get(baseUrl + "/actuator/health", null, "application/json");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Sends a GET and returns only the status code (the body is read and thrown away).
     *
     * @param url         the full URL
     * @param accessToken a token to send, or null
     * @param accept      the Accept header, for example "text/html"
     * @return the HTTP status
     * @throws IOException          when there is no answer
     * @throws InterruptedException if the program is stopped while waiting
     */
    static int get(String url, String accessToken, String accept) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", accept)
                .GET();
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /**
     * Sends a JSON POST and returns the whole response.
     *
     * @param url         the full URL
     * @param jsonBody    the request body
     * @param accessToken a token to send, or null
     * @return the response with its body as text
     * @throws IOException          when there is no answer
     * @throws InterruptedException if the program is stopped while waiting
     */
    static HttpResponse<String> post(String url, String jsonBody, String accessToken)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Sends a DELETE with a token and returns the status code.
     *
     * @param url         the full URL
     * @param accessToken the token to send
     * @return the HTTP status
     * @throws IOException          when there is no answer
     * @throws InterruptedException if the program is stopped while waiting
     */
    static int delete(String url, String accessToken) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + accessToken)
                .DELETE()
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /**
     * Stops setup with a plain message when a step did not answer as expected.
     *
     * @param response the answer
     * @param expected the status it should have
     * @param what     the step, for the message
     */
    static void requireStatus(HttpResponse<String> response, int expected, String what) {
        if (response.statusCode() != expected) {
            // The services' error bodies are short {"message": ...} texts with no secrets.
            String body = response.body();
            if (body.length() > 200) {
                body = body.substring(0, 200);
            }
            throw new IllegalStateException(what + " answered " + response.statusCode()
                    + " instead of " + expected + ": " + body);
        }
    }

    // ------------------------------------------------------------------ tiny JSON readers

    /**
     * Reads a text field from a flat JSON object, enough for the token in Auth's answer. A JSON
     * library would be the normal choice; this file has no dependencies on purpose.
     *
     * @param json  the response body
     * @param field the field name
     * @return the field's text
     */
    static String jsonText(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("no \"" + field + "\" in the answer");
        }
        return matcher.group(1);
    }

    /**
     * Reads a whole-number field from a flat JSON object.
     *
     * @param json  the response body
     * @param field the field name
     * @return the number
     */
    static long jsonNumber(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("no \"" + field + "\" in the answer");
        }
        return Long.parseLong(matcher.group(1));
    }

    // ------------------------------------------------------------------ small helpers

    /**
     * Returns an argument or its default.
     *
     * @param args         the command-line arguments
     * @param index        which one
     * @param defaultValue used when it is missing
     * @return the value
     */
    static String argOrDefault(String[] args, int index, String defaultValue) {
        if (args.length > index) {
            return args[index];
        }
        return defaultValue;
    }

    /**
     * The innermost cause's message, so a failure prints one plain line instead of a stack trace.
     *
     * @param error the exception
     * @return its root cause's message
     */
    static String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause.getMessage() == null) {
            return cause.getClass().getSimpleName();
        }
        return cause.getMessage();
    }
}
