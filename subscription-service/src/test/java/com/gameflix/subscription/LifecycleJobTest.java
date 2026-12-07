package com.gameflix.subscription;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link LifecycleJob} (run 16-renewal-and-grace, spec.md contract; idea.md
 * Constraints; docs/SPEC-R2.md section 3.6): the job only calls
 * {@code SubscriptionService.processDue(clock.instant())}, and a failure never escapes the timer.
 *
 * <p>Plain Mockito: the service is a mock and the clock is fixed. No Spring context, no timer.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class LifecycleJobTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    @Mock
    private SubscriptionService subscriptionService;

    // Run 18 fixture change: the job now also closes stale sessions through EntitlementService.
    @Mock
    private EntitlementService entitlementService;

    /**
     * Run 16. Rule (idea.md Constraints: "The job class only calls the service method with
     * clock.instant()").
     * Sends: run() with a clock fixed at 2026-12-08T12:00:00Z.
     * Expects: subscriptionService.processDue(2026-12-08T12:00:00Z) is called once.
     */
    @Test
    void run_callsProcessDueWithTheClocksInstant() {
        LifecycleJob job = new LifecycleJob(subscriptionService, entitlementService, Clock.fixed(NOW, ZoneOffset.UTC));

        job.run();

        verify(subscriptionService).processDue(NOW);
    }

    /**
     * Run 16. EDGE CASE. Rule (contract: "inside a try/catch that logs and returns"): a failure in
     * processDue is logged, not thrown, so the scheduler keeps running the job.
     * Sends: run() while processDue throws a RuntimeException.
     * Expects: run() does not throw.
     */
    @Test
    void run_whenProcessDueThrows_doesNotThrow() {
        doThrow(new RuntimeException("simulated database failure")).when(subscriptionService).processDue(any());
        LifecycleJob job = new LifecycleJob(subscriptionService, entitlementService, Clock.fixed(NOW, ZoneOffset.UTC));

        assertDoesNotThrow(job::run);
    }

    /**
     * Run 18, AC-3. Rule (SPEC-R2 7.6; contract LifecycleJob): each run also closes stale sessions
     * with the same moment.
     * Sends: run() with a clock fixed at 2026-12-08T12:00:00Z.
     * Expects: processDue(NOW) and closeStale(NOW) are both called once.
     */
    @Test
    void run_callsProcessDueAndCloseStaleWithTheClocksInstant() {
        LifecycleJob job = new LifecycleJob(subscriptionService, entitlementService, Clock.fixed(NOW, ZoneOffset.UTC));

        job.run();

        verify(subscriptionService).processDue(NOW);
        verify(entitlementService).closeStale(NOW);
    }

    /**
     * Run 18. EDGE CASE. Rule (contract: each call in its own try/catch): a failing processDue
     * does not stop stale sessions from being closed.
     * Sends: run() while processDue throws a RuntimeException.
     * Expects: run() does not throw; closeStale(NOW) is still called.
     */
    @Test
    void run_whenProcessDueThrows_closeStaleStillRuns() {
        doThrow(new RuntimeException("simulated database failure")).when(subscriptionService).processDue(any());
        LifecycleJob job = new LifecycleJob(subscriptionService, entitlementService, Clock.fixed(NOW, ZoneOffset.UTC));

        assertDoesNotThrow(job::run);

        verify(entitlementService).closeStale(NOW);
    }
}
