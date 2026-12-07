package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads and writes {@link PendingPlanChange} rows, keyed by the subscription's id (inherited
 * {@code findById}, {@code save}, {@code delete}).
 *
 * <p>Where it sits: {@link SubscriptionService} → <b>PendingPlanChangeRepository</b> → table
 * {@code pending_plan_change}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 7.5.
 */
public interface PendingPlanChangeRepository extends JpaRepository<PendingPlanChange, Long> {
}
