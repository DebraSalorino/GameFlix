package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link Subscription} rows.
 *
 * <p>Where it sits: {@link SubscriptionService} and {@link EntitlementService} →
 * <b>repository</b> → database. Spring Data JPA builds each query from the method name.
 *
 * <p>Satisfies docs/SPEC.md section 7 (checkout, payment confirmation, current subscription,
 * access condition 1).
 */
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    /**
     * The user's subscriptions in one status; used to find older PENDING ones at checkout.
     *
     * @param userId the user's id
     * @param status the status to look for
     * @return the matching subscriptions
     */
    List<Subscription> findByUserIdAndStatus(Long userId, SubscriptionStatus status);

    /**
     * The user's ACTIVE (or other status) subscription with the latest period end. Whether it is
     * still current is decided in Java by the caller, against the clock.
     *
     * @param userId the user's id
     * @param status normally ACTIVE
     * @return the subscription, or empty
     */
    Optional<Subscription> findFirstByUserIdAndStatusOrderByPeriodEndDesc(Long userId, SubscriptionStatus status);
}
