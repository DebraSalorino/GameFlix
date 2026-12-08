package com.gameflix.subscription;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.Instant;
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

    /**
     * Subscriptions in one status whose paid period ended before a moment; the lifecycle job's
     * steps 1 (CANCELED) and 2 (ACTIVE).
     *
     * @param status the status
     * @param moment usually now
     * @return the matching subscriptions
     */
    List<Subscription> findByStatusAndPeriodEndBefore(SubscriptionStatus status, Instant moment);

    /**
     * Subscriptions in one status whose grace period started at or before a moment; the lifecycle
     * job's step 3 (GRACE, moment = now minus 7 days).
     *
     * @param status the status
     * @param moment the latest grace start that counts
     * @return the matching subscriptions
     */
    List<Subscription> findByStatusAndGraceStartedAtLessThanEqual(SubscriptionStatus status, Instant moment);

    /**
     * Loads a subscription and locks its row until the transaction ends ("SELECT ... FOR UPDATE"),
     * so two payment confirmations for one checkout take turns (run 15 review).
     *
     * @param id the subscription's id
     * @return the subscription, or empty
     */
    // @Lock(PESSIMISTIC_WRITE): other transactions wait for this row. "WithLock" is only part of
    // the method's name; Spring Data reads "findBy...Id".
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Subscription> findWithLockById(Long id);

    /**
     * Every subscription of one user, in every state, newest first: the data export (SPEC-R2 4.6).
     *
     * @param userId the user
     * @return the subscriptions
     */
    List<Subscription> findByUserIdOrderByIdDesc(Long userId);
}
