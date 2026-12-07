package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * One user's subscription to a plan, stored as a row of the table {@code subscription}.
 *
 * <p>Where it sits: {@link SubscriptionService} creates it at checkout (PENDING) and activates
 * or deletes it when payment is confirmed; {@link EntitlementService} reads it for the first
 * access condition.
 *
 * <p>Satisfies docs/SPEC.md section 7 (table {@code subscription}). {@code user_id} is a plain
 * number with no foreign key: users live in the Auth Service's schema.
 */
@Entity
@Table(name = "subscription")
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The Auth Service's user id (the token's "sub"). No foreign key into another schema.
    @Column(name = "user_id", nullable = false)
    private Long userId;

    // @ManyToOne: many subscriptions can point to one plan. @JoinColumn names the column plan_id.
    // The plan is loaded together with the subscription (the default for @ManyToOne).
    @ManyToOne(optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private Plan plan;

    // @Enumerated(STRING) with VARCHAR(20): the name is stored as text, not a MySQL ENUM (rule E-4).
    @Enumerated(EnumType.STRING)
    @Column(name = "billing_interval", nullable = false, columnDefinition = "VARCHAR(20)")
    private BillingInterval billingInterval;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "VARCHAR(20)")
    private SubscriptionStatus status;

    // The currency of the user's region at checkout, for example "EUR".
    @Column(name = "currency_code", nullable = false, length = 3)
    private String currencyCode;

    // When the user ticked the withdrawal acknowledgement, and which wording they agreed to.
    @Column(name = "withdrawal_acknowledged_at", nullable = false)
    private Instant withdrawalAcknowledgedAt;

    @Column(name = "policy_version", nullable = false, length = 20)
    private String policyVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Null while PENDING; set to one month or one year after payment.
    @Column(name = "period_end")
    private Instant periodEnd;

    // When the user canceled (status CANCELED); null otherwise (docs/SPEC-R2.md section 7.3).
    @Column(name = "canceled_at")
    private Instant canceledAt;

    // When a failed renewal started the 7-day grace period (status GRACE; run 16).
    @Column(name = "grace_started_at")
    private Instant graceStartedAt;

    // The simulated payment method: "OK" or "FAILING" (run 16 switches it).
    @Column(name = "payment_method_status", nullable = false, length = 20)
    private String paymentMethodStatus = "OK";

    // @Version: optimistic locking (run 16 review, V4__subscription_version.sql). Hibernate adds 1
    // on every update and refuses to save a copy read before someone else's change, so the
    // lifecycle job and a user's cancel or payment can never overwrite each other unseen.
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected Subscription() {
    }

    /**
     * Creates a new PENDING subscription at checkout. It is ACTIVE only after payment.
     *
     * @param userId                   the user's id from the token
     * @param plan                     the chosen plan
     * @param billingInterval          MONTHLY or ANNUAL
     * @param currencyCode             the currency of the user's region
     * @param withdrawalAcknowledgedAt when the acknowledgement was given (the checkout moment)
     * @param policyVersion            the wording version, "2026-12"
     * @param createdAt                the checkout moment
     */
    public Subscription(Long userId, Plan plan, BillingInterval billingInterval, String currencyCode,
                        Instant withdrawalAcknowledgedAt, String policyVersion, Instant createdAt) {
        this.userId = userId;
        this.plan = plan;
        this.billingInterval = billingInterval;
        this.status = SubscriptionStatus.PENDING;
        this.currencyCode = currencyCode;
        this.withdrawalAcknowledgedAt = withdrawalAcknowledgedAt;
        this.policyVersion = policyVersion;
        this.createdAt = createdAt;
    }

    /**
     * Turns a PENDING subscription into an ACTIVE one after payment.
     *
     * @param newPeriodEnd when the paid period ends
     */
    public void activate(Instant newPeriodEnd) {
        this.status = SubscriptionStatus.ACTIVE;
        this.periodEnd = newPeriodEnd;
    }

    /**
     * Cancels at the end of the period: status CANCELED, access continues until {@code periodEnd},
     * which does not change (docs/SPEC-R2.md section 7.3; no refund).
     *
     * @param when the moment of canceling
     */
    public void cancel(Instant when) {
        this.status = SubscriptionStatus.CANCELED;
        this.canceledAt = when;
    }

    /**
     * Starts the 7-day grace period after a failed renewal (docs/SPEC-R2.md section 7.4; run 16).
     *
     * @param when the moment the renewal failed
     */
    public void startGrace(Instant when) {
        this.status = SubscriptionStatus.GRACE;
        this.graceStartedAt = when;
    }

    /**
     * A successful renewal: still ACTIVE, paid until the new end (docs/SPEC-R2.md section 7.4).
     *
     * @param newPeriodEnd one interval after the old end
     */
    public void renew(Instant newPeriodEnd) {
        this.periodEnd = newPeriodEnd;
    }

    /**
     * Moves the subscription to another plan: at once for an upgrade, at renewal for a scheduled
     * downgrade (docs/SPEC-R2.md section 7.5). The period end does not change.
     *
     * @param newPlan the new plan
     */
    public void changePlan(Plan newPlan) {
        this.plan = newPlan;
    }

    /** The 7-day grace period ended without payment: no access until the user pays. */
    public void markPastDue() {
        this.status = SubscriptionStatus.PAST_DUE;
    }

    /** A canceled subscription whose paid period has ended. */
    public void expire() {
        this.status = SubscriptionStatus.EXPIRED;
    }

    /**
     * The overdue payment was made: ACTIVE again, grace cleared, payment method working.
     *
     * @param newPeriodEnd the new end of the paid period
     */
    public void recover(Instant newPeriodEnd) {
        this.status = SubscriptionStatus.ACTIVE;
        this.periodEnd = newPeriodEnd;
        this.graceStartedAt = null;
        this.paymentMethodStatus = "OK";
    }

    /**
     * Switches the simulated payment method (D-68).
     *
     * @param newStatus "OK" or "FAILING"
     */
    public void setPaymentMethodStatus(String newStatus) {
        this.paymentMethodStatus = newStatus;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the owner's user id */
    public Long getUserId() {
        return userId;
    }

    /** @return the plan */
    public Plan getPlan() {
        return plan;
    }

    /** @return MONTHLY or ANNUAL */
    public BillingInterval getBillingInterval() {
        return billingInterval;
    }

    /** @return PENDING, ACTIVE, GRACE, PAST_DUE, CANCELED or EXPIRED */
    public SubscriptionStatus getStatus() {
        return status;
    }

    /** @return the currency code */
    public String getCurrencyCode() {
        return currencyCode;
    }

    /** @return when the withdrawal acknowledgement was given */
    public Instant getWithdrawalAcknowledgedAt() {
        return withdrawalAcknowledgedAt;
    }

    /** @return the acknowledgement wording version */
    public String getPolicyVersion() {
        return policyVersion;
    }

    /** @return when the checkout happened */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return the end of the paid period, or null while PENDING */
    public Instant getPeriodEnd() {
        return periodEnd;
    }

    /** @return when the user canceled, or null */
    public Instant getCanceledAt() {
        return canceledAt;
    }

    /** @return when the grace period started, or null */
    public Instant getGraceStartedAt() {
        return graceStartedAt;
    }

    /** @return "OK" or "FAILING" */
    public String getPaymentMethodStatus() {
        return paymentMethodStatus;
    }
}
