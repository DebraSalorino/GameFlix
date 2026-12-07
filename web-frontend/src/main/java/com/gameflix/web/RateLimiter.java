package com.gameflix.web;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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

    // Key → the times of its counted attempts, oldest first. ConcurrentHashMap: safe when many
    // requests arrive at once.
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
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
     *         (nothing is counted)
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        Instant now = clock.instant();
        Deque<Instant> times = attempts.computeIfAbsent(key, unused -> new ArrayDeque<>());
        // synchronized: two requests for the same key take turns, so the count stays exact.
        synchronized (times) {
            forgetOld(times, now, window);
            if (times.size() >= limit) {
                return false;
            }
            times.addLast(now);
            return true;
        }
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
        Deque<Instant> times = attempts.computeIfAbsent(key, unused -> new ArrayDeque<>());
        synchronized (times) {
            forgetOld(times, now, window);
            if (times.isEmpty()) {
                return 1;
            }
            Duration wait = Duration.between(now, times.peekFirst().plus(window));
            // Round up to whole minutes: 14 minutes 1 second → 15.
            long minutes = (wait.toSeconds() + 59) / 60;
            return Math.max(1, minutes);
        }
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
}
