package com.gameflix.web;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counts recent attempts per key (an email or a browser address) in a sliding time window, in
 * memory.
 *
 * <p>Where it sits: {@link RateLimitInterceptor} asks it before a sign-in or registration form
 * reaches its controller; nothing is stored in a database.
 *
 * <p>Satisfies docs/SPEC-R2.md section 5 ("One class, RateLimiter: an in-memory map from a key to
 * the times of recent attempts (sliding window), using the injected Clock"; REQ-SEC-007 to 009;
 * D-72). Counts are lost when the frontend restarts and are per container (KNOWN_LIMITATIONS).
 */
// @Component: Spring creates one shared instance, so all requests share the same counts.
@Component
public class RateLimiter {

    // The longest window any limit uses (registration: one hour). Older attempts never count.
    private static final Duration LONGEST_WINDOW = Duration.ofHours(1);

    // Every this many calls, keys whose attempts have all expired are removed (run 08 review).
    private static final int SWEEP_EVERY_CALLS = 1000;

    // Key → the times of its counted attempts, oldest first. Every change to a key's queue happens
    // inside ConcurrentHashMap.compute, which runs one at a time per key, so the counts stay exact
    // when many requests arrive at once, and an empty queue can be removed safely.
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final AtomicInteger callsSinceSweep = new AtomicInteger();
    private final Clock clock;

    /** @param clock the time source (fixed in tests) */
    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts one attempt for a key if it is still under its limit.
     *
     * @param key    for example "login-account:debra@example.test"
     * @param limit  attempts allowed inside one window
     * @param window the window's length, for example 15 minutes
     * @return true if the attempt is allowed (and is now counted); false if the limit is reached
     *         (SECURITY: nothing is counted, so waiting out the window always works)
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        Instant now = clock.instant();
        sweepNowAndThen(now);
        boolean[] allowed = {false};
        attempts.compute(key, (unused, times) -> {
            Deque<Instant> current = times;
            if (current == null) {
                current = new ArrayDeque<>();
            }
            forgetOld(current, now, window);
            if (current.size() < limit) {
                current.addLast(now);
                allowed[0] = true;
            }
            // Returning null removes the key, so expired keys do not stay in memory.
            if (current.isEmpty()) {
                return null;
            }
            return current;
        });
        return allowed[0];
    }

    /**
     * Whether a key is still under its limit, without counting anything. Lets the interceptor
     * check every limit before it counts one (run 08 review).
     *
     * @param key    the key
     * @param limit  attempts allowed inside one window
     * @param window the window's length
     * @return true if one more attempt would be allowed right now
     */
    public boolean wouldAllow(String key, int limit, Duration window) {
        Instant now = clock.instant();
        boolean[] allowed = {true};
        attempts.computeIfPresent(key, (unused, times) -> {
            forgetOld(times, now, window);
            allowed[0] = times.size() < limit;
            if (times.isEmpty()) {
                return null;
            }
            return times;
        });
        return allowed[0];
    }

    /**
     * How long until a key may try again: until its oldest counted attempt leaves the window.
     *
     * @param key    the key that was refused
     * @param window the window's length
     * @return whole minutes, rounded up, at least 1
     */
    public long minutesUntilAllowed(String key, Duration window) {
        Instant now = clock.instant();
        long[] minutes = {1};
        attempts.computeIfPresent(key, (unused, times) -> {
            forgetOld(times, now, window);
            if (!times.isEmpty()) {
                Duration wait = Duration.between(now, times.peekFirst().plus(window));
                // Round up to whole minutes from milliseconds: 14 min 0.4 s → 15.
                long rounded = (wait.toMillis() + 59_999) / 60_000;
                minutes[0] = Math.max(1, rounded);
            }
            if (times.isEmpty()) {
                return null;
            }
            return times;
        });
        return minutes[0];
    }

    /**
     * Drops attempts that have left the window; an attempt exactly {@code window} old no longer
     * counts.
     *
     * @param times  a key's attempts, oldest first
     * @param now    the current moment
     * @param window the window's length
     */
    private void forgetOld(Deque<Instant> times, Instant now, Duration window) {
        Instant windowStart = now.minus(window);
        while (!times.isEmpty() && !times.peekFirst().isAfter(windowStart)) {
            times.removeFirst();
        }
    }

    /**
     * Every {@code SWEEP_EVERY_CALLS} calls, removes keys whose attempts are all older than the
     * longest window, so keys that are never seen again (for example made-up emails) do not fill
     * memory (run 08 review).
     *
     * @param now the current moment
     */
    private void sweepNowAndThen(Instant now) {
        if (callsSinceSweep.incrementAndGet() < SWEEP_EVERY_CALLS) {
            return;
        }
        callsSinceSweep.set(0);
        for (String key : attempts.keySet()) {
            attempts.computeIfPresent(key, (unused, times) -> {
                forgetOld(times, now, LONGEST_WINDOW);
                if (times.isEmpty()) {
                    return null;
                }
                return times;
            });
        }
    }
}
