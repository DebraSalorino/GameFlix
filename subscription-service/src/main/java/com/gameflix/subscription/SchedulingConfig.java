package com.gameflix.subscription;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on Spring's scheduler, which runs methods marked {@code @Scheduled} on a timer, unless
 * {@code gameflix.jobs.enabled} is false.
 *
 * <p>Where it sits: read once at startup. Later runs add thin job classes whose timer method only
 * calls one service method with {@code clock.instant()}; all rules live in that service method,
 * so Mockito tests need no timer (docs/SPEC-R2.md section 3.6, reverses D-08 and D-45). No job
 * exists yet.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.6 ("gameflix.jobs.enabled (default true; false in
 * tests)").
 */
// @Configuration: a class Spring reads for settings at startup.
// @EnableScheduling: start the scheduler that runs @Scheduled methods.
// @ConditionalOnProperty: only when gameflix.jobs.enabled is true (or not set at all), so tests
// can switch every job off.
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "gameflix.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
