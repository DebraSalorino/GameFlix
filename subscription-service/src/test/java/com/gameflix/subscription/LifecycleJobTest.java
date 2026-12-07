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

    /**
     * Run 16. Rule (idea.md Constraints: "The job class only calls the service method with
     * clock.instant()").
     * Sends: run() with a clock fixed at 2026-12-08T12:00:00Z.
     * Expects: subscriptionService.processDue(2026-12-08T12:00:00Z) is called once.
     */
    @Test
    void run_callsProcessDueWithTheClocksInstant() {
        LifecycleJob job = new LifecycleJob(subscriptionService, Clock.fixed(NOW, ZoneOffset.UTC));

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
        LifecycleJob job = new LifecycleJob(subscriptionService, Clock.fixed(NOW, ZoneOffset.UTC));

        assertDoesNotThrow(job::run);
    }
}
