package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A downgrade waiting for the end of the paid period (table {@code pending_plan_change}).
 *
 * <p>Where it sits: {@link SubscriptionService} saves one when the user chooses "Switch at
 * renewal", removes it on "Keep my current plan", an upgrade or a cancellation, and applies it at
 * renewal ({@code processDue} step 2) before charging the new plan's price.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 7.1 and 7.5 (REQ-SUB-035 to 037).
 */
// @Entity: maps to a table. @Table: pending_plan_change (created by V5__pending_plan_change.sql).
@Entity
@Table(name = "pending_plan_change")
public class PendingPlanChange {

    // @Id without @GeneratedValue: the subscription's own id is the key (at most one per
    // subscription), so it is set by the code, not by the database.
    @Id
    @Column(name = "subscription_id")
    private Long subscriptionId;

    // @ManyToOne: the plan it will switch to; @JoinColumn names the column.
    @ManyToOne
    @JoinColumn(name = "new_plan_id", nullable = false)
    private Plan newPlan;

    // When the switch happens: the subscription's period end at the time it was scheduled.
    @Column(name = "effective_at", nullable = false)
    private Instant effectiveAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected PendingPlanChange() {
    }

    /**
     * @param subscriptionId the subscription that will change
     * @param newPlan        the lower plan
     * @param effectiveAt    when (the period end)
     * @param createdAt      when it was scheduled
     */
    public PendingPlanChange(Long subscriptionId, Plan newPlan, Instant effectiveAt, Instant createdAt) {
        this.subscriptionId = subscriptionId;
        this.newPlan = newPlan;
        this.effectiveAt = effectiveAt;
        this.createdAt = createdAt;
    }

    /** @return the subscription's id */
    public Long getSubscriptionId() {
        return subscriptionId;
    }

    /** @return the plan it will switch to */
    public Plan getNewPlan() {
        return newPlan;
    }

    /** @return when it switches */
    public Instant getEffectiveAt() {
        return effectiveAt;
    }

    /** @return when it was scheduled */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
