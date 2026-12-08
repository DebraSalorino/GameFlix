package com.gameflix.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.concurrent.TimeUnit;

/**
 * Anonymizes accounts whose 14-day recovery period is over. Thin on purpose: every rule is in
 * {@link AccountDeletionService#anonymizeDue}, which tests call with a chosen moment.
 *
 * <p>Where it sits: Spring's scheduler (on unless gameflix.jobs.enabled is false, see
 * {@link SchedulingConfig}) → <b>AccountDeletionJob</b> → {@link AccountDeletionService}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 3.6 and 4.6.
 */
// @Component: Spring creates one instance; its @Scheduled method then runs on the timer.
@Component
public class AccountDeletionJob {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionJob.class);

    private final AccountDeletionService accountDeletionService;
    private final Clock clock;

    /**
     * @param accountDeletionService the anonymization rules
     * @param clock                  the current moment
     */
    public AccountDeletionJob(AccountDeletionService accountDeletionService, Clock clock) {
        this.accountDeletionService = accountDeletionService;
        this.clock = clock;
    }

    /** Runs the anonymization once; an error is logged and the next run tries again. */
    // @Scheduled: Spring calls this every gameflix.jobs.interval-seconds, counted from the end of
    // the previous run.
    @Scheduled(fixedDelayString = "${gameflix.jobs.interval-seconds}", timeUnit = TimeUnit.SECONDS)
    public void run() {
        try {
            int anonymized = accountDeletionService.anonymizeDue(clock.instant());
            if (anonymized > 0) {
                log.info("Anonymized {} account(s) after their recovery period", anonymized);
            }
        } catch (RuntimeException failure) {
            // SECURITY: the kind of error only, no account data (docs/SPEC-R2.md section 3.6).
            log.warn("Account anonymization failed this time: {}", failure.getClass().getSimpleName());
        }
    }
}
