package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The in-memory sliding window behind login and registration limits (run 08-rate-limiting,
 * spec.md AC-1; idea.md "Done when" 2; docs/SPEC-R2.md section 5; REQ-SEC-007 to 009).
 *
 * <p>Where it sits: {@link RateLimitInterceptor} asks {@link RateLimiter} before every login or
 * registration POST. Here the limiter is created directly with a clock the test moves by hand, so
 * "15 minutes later" takes no real time. No Spring, no server.
 */
class RateLimiterTest {

    /** The moment every test starts at. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    /** The login limit and window from SPEC-R2 section 5. */
    private static final int LIMIT = 15;
    private static final Duration WINDOW = Duration.ofMinutes(15);

    /**
     * A clock whose time only changes when the test says so.
     *
     * <p>Where it sits: passed to the RateLimiter constructor in place of the system clock.
     */
    private static final class MutableClock extends Clock {

        private Instant now;

        /** @param start the first time the clock shows */
        MutableClock(Instant start) {
            this.now = start;
        }

        /** @param amount how far to move the clock forward */
        void advance(Duration amount) {
            now = now.plus(amount);
        }

        /** @return the time the test has set */
        @Override
        public Instant instant() {
            return now;
        }

        /** @return UTC; the limiter only uses instants */
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /** @return this clock; the zone does not matter here */
        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    /**
     * Rule AC-1: 15 attempts in the window pass and the 16th fails.
     * Sends: 16 tryAcquire("a", 15, 15 minutes) at the same instant T0.
     * Expects: the first 15 return true; the 16th returns false.
     */
    @Test
    void fifteenPass_sixteenthFails() {
        RateLimiter limiter = new RateLimiter(new MutableClock(T0));

        for (int attempt = 1; attempt <= LIMIT; attempt++) {
            assertTrue(limiter.tryAcquire("a", LIMIT, WINDOW), "attempt " + attempt + " should pass");
        }
        assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW), "the 16th attempt should fail");
    }

    /**
     * Rule AC-1: the limiter says how many minutes are left, as the 429 page shows them.
     * Sends: 15 attempts at T0, then minutesUntilAllowed("a", 15 minutes) still at T0.
     * Expects: 15.
     */
    @Test
    void minutesUntilAllowed_rightAfterTheLimit_isTheWholeWindow() {
        RateLimiter limiter = new RateLimiter(new MutableClock(T0));
        exhaust(limiter, "a");

        assertEquals(15, limiter.minutesUntilAllowed("a", WINDOW));
    }

    /**
     * Rule AC-1: the minutes left shrink as time passes.
     * Sends: 15 attempts at T0, the clock moved to T0 + 10 minutes, then minutesUntilAllowed.
     * Expects: 5.
     */
    @Test
    void minutesUntilAllowed_tenMinutesLater_isFive() {
        MutableClock clock = new MutableClock(T0);
        RateLimiter limiter = new RateLimiter(clock);
        exhaust(limiter, "a");

        clock.advance(Duration.ofMinutes(10));

        assertEquals(5, limiter.minutesUntilAllowed("a", WINDOW));
        assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW), "still limited after 10 minutes");
    }

    /**
     * Rule AC-1: 15 minutes after the first attempt, attempts work again; an attempt exactly
     * 15 minutes old no longer counts.
     * Sends: 15 attempts at T0, the clock moved to exactly T0 + 15 minutes, then tryAcquire.
     * Expects: true.
     */
    @Test
    void afterTheWindow_attemptsPassAgain() {
        MutableClock clock = new MutableClock(T0);
        RateLimiter limiter = new RateLimiter(clock);
        exhaust(limiter, "a");
        assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW), "limited inside the window");

        clock.advance(WINDOW);

        assertTrue(limiter.tryAcquire("a", LIMIT, WINDOW), "an attempt exactly 15 minutes old no longer counts");
    }

    /**
     * Rule AC-1: an attempt one second short of 15 minutes old still counts (the boundary is
     * exact, not rounded).
     * Sends: 15 attempts at T0, the clock moved to T0 + 14:59, then tryAcquire.
     * Expects: false.
     */
    @Test
    void oneSecondBeforeTheWindowEnds_stillLimited() {
        MutableClock clock = new MutableClock(T0);
        RateLimiter limiter = new RateLimiter(clock);
        exhaust(limiter, "a");

        clock.advance(WINDOW.minusSeconds(1));

        assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW));
        assertEquals(1, limiter.minutesUntilAllowed("a", WINDOW), "one second left rounds up to 1 minute");
    }

    /**
     * Rule AC-1: two keys do not affect each other.
     * Sends: 15 attempts for "a" (now limited), then tryAcquire("b", 15, 15 minutes).
     * Expects: "a" fails, "b" passes.
     */
    @Test
    void otherKey_isNotAffected() {
        RateLimiter limiter = new RateLimiter(new MutableClock(T0));
        exhaust(limiter, "a");

        assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW), "a is limited");
        assertTrue(limiter.tryAcquire("b", LIMIT, WINDOW), "b has its own count");
    }

    /**
     * Rule (contract): a refused attempt is not recorded, so it does not push the wait further out.
     * Sends: 15 attempts at T0, 5 refused attempts at T0 + 10 minutes, the clock moved to
     * T0 + 15 minutes, then tryAcquire.
     * Expects: true (the refused attempts at T0 + 10 do not count).
     */
    @Test
    void refusedAttempts_areNotRecorded() {
        MutableClock clock = new MutableClock(T0);
        RateLimiter limiter = new RateLimiter(clock);
        exhaust(limiter, "a");

        clock.advance(Duration.ofMinutes(10));
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertFalse(limiter.tryAcquire("a", LIMIT, WINDOW));
        }
        clock.advance(Duration.ofMinutes(5));

        assertTrue(limiter.tryAcquire("a", LIMIT, WINDOW));
    }

    /** Uses up the 15 allowed attempts for the key at the clock's current time. */
    private static void exhaust(RateLimiter limiter, String key) {
        for (int attempt = 1; attempt <= LIMIT; attempt++) {
            assertTrue(limiter.tryAcquire(key, LIMIT, WINDOW), "attempt " + attempt + " should pass");
        }
    }

    /**
     * Run 08 review. Rule: wouldAllow only looks; it never counts an attempt.
     * Sends: 20 wouldAllow calls on key "a", then 15 tryAcquire.
     * Expects: every wouldAllow is true and all 15 tryAcquire still pass.
     */
    @Test
    void wouldAllow_countsNothing() {
        RateLimiter limiter = new RateLimiter(new MutableClock(T0));
        for (int call = 1; call <= 20; call++) {
            assertTrue(limiter.wouldAllow("a", LIMIT, WINDOW));
        }
        for (int attempt = 1; attempt <= LIMIT; attempt++) {
            assertTrue(limiter.tryAcquire("a", LIMIT, WINDOW));
        }
        assertFalse(limiter.wouldAllow("a", LIMIT, WINDOW));
    }

    /**
     * Run 08 review. Rule: the minutes left are rounded up from milliseconds, not seconds.
     * Sends: 15 attempts at T0, then minutesUntilAllowed at T0 + 59.6 seconds (14 min 0.4 s left).
     * Expects: 15, not 14.
     */
    @Test
    void minutesUntilAllowed_roundsUpFractionsOfASecond() {
        MutableClock clock = new MutableClock(T0);
        RateLimiter limiter = new RateLimiter(clock);
        for (int attempt = 1; attempt <= LIMIT; attempt++) {
            limiter.tryAcquire("a", LIMIT, WINDOW);
        }
        clock.advance(Duration.ofMillis(59_600));

        assertEquals(15, limiter.minutesUntilAllowed("a", WINDOW));
    }
}
