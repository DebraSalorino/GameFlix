package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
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
     * The user's newest subscription (highest id) in any of the given statuses: the "current"
     * subscription of docs/SPEC-R2.md section 7.2 when called with ACTIVE, GRACE, PAST_DUE and
     * CANCELED.
     *
     * @param userId   the user's id
     * @param statuses the statuses that count
     * @return the subscription, or empty
     */
    Optional<Subscription> findFirstByUserIdAndStatusInOrderByIdDesc(Long userId, Collection<SubscriptionStatus> statuses);
}
