package com.gameflix.subscription;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * The subscription lifecycle on a timer: renewals, grace periods and expiry.
 *
 * <p>Where it sits: Spring's scheduler (enabled by {@link SchedulingConfig}) → <b>LifecycleJob</b>
 * → {@link SubscriptionService#processDue} and {@link EntitlementService#closeStale}. The job is deliberately thin: every rule lives in the
 * service method, which takes "now" as a parameter so tests need no timer.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 3.6 and 7.4 (REQ-SUB-020 to 023, 026 to 028; ADR-007).
 */
// @Component: Spring creates one instance; its @Scheduled method then runs on the timer.
@Component
public class LifecycleJob {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(LifecycleJob.class);

    private final SubscriptionService subscriptionService;
    private final EntitlementService entitlementService;
    private final Clock clock;

    /**
     * @param subscriptionService the lifecycle rules
     * @param entitlementService  closes stale play sessions (run 18)
     * @param clock               the time source
     */
    public LifecycleJob(SubscriptionService subscriptionService, EntitlementService entitlementService, Clock clock) {
        this.subscriptionService = subscriptionService;
        this.entitlementService = entitlementService;
        this.clock = clock;
    }

    /**
     * Runs the due lifecycle steps once. A failure is logged and the job simply runs again next
     * time (docs/SPEC-R2.md section 3.6).
     */
    // @Scheduled: Spring calls this every gameflix.jobs.interval-seconds, counted from the end of
    // the previous run (fixedDelay), so two runs never overlap.
    @Scheduled(fixedDelayString = "${gameflix.jobs.interval-seconds}", timeUnit = TimeUnit.SECONDS)
    public void run() {
        Instant now = clock.instant();
        try {
            subscriptionService.processDue(now);
        } catch (RuntimeException failure) {
            // Only the kind of failure, never subscription or user data.
            log.error("Lifecycle job failed: {}", failure.getClass().getSimpleName());
        }
        // Separately, so a failure above does not stop it (docs/SPEC-R2.md section 7.6).
        try {
            entitlementService.closeStale(now);
        } catch (RuntimeException failure) {
            log.error("Closing stale sessions failed: {}", failure.getClass().getSimpleName());
        }
    }
}
