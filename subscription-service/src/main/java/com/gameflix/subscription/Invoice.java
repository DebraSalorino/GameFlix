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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One (simulated) charge: the first payment, a renewal or an upgrade (table {@code invoice}).
 *
 * <p>Where it sits: {@link SubscriptionService} writes an INITIAL invoice when a checkout is paid
 * and lists a user's invoices for the account page's billing history; runs 16 and 17 add RENEWAL
 * and UPGRADE invoices.
 *
 * <p>Satisfies docs/SPEC-R2.md section 7.1 ({@code invoice}; REQ-SUB-032).
 */
// @Entity: maps to a table. @Table: invoice (created by V3__subscription_states.sql).
@Entity
@Table(name = "invoice")
public class Invoice {

    /** What the charge was for. Stored as text (rule E-4). */
    public enum Kind { INITIAL, RENEWAL, UPGRADE }

    /** Whether the (simulated) charge succeeded. Stored as text. */
    public enum Outcome { PAID, FAILED }

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @ManyToOne: many invoices belong to one subscription; @JoinColumn names the column.
    @ManyToOne
    @JoinColumn(name = "subscription_id", nullable = false, updatable = false)
    private Subscription subscription;

    // The owner, so a user's invoices are found without going through each subscription.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // @Enumerated(STRING): store the name ("INITIAL"), not a number.
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = 20)
    private Kind kind;

    // Money as BigDecimal: exact cents, never a floating-point number.
    @Column(name = "amount", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency_code", nullable = false, updatable = false, length = 3)
    private String currencyCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = 20)
    private Outcome outcome;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected Invoice() {
    }

    /**
     * @param subscription the subscription charged
     * @param userId       its owner
     * @param kind         INITIAL, RENEWAL or UPGRADE
     * @param amount       the price charged
     * @param currencyCode the currency, for example "EUR"
     * @param outcome      PAID or FAILED
     * @param createdAt    when the charge happened
     */
    public Invoice(Subscription subscription, Long userId, Kind kind, BigDecimal amount, String currencyCode,
                   Outcome outcome, Instant createdAt) {
        this.subscription = subscription;
        this.userId = userId;
        this.kind = kind;
        this.amount = amount;
        this.currencyCode = currencyCode;
        this.outcome = outcome;
        this.createdAt = createdAt;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the subscription charged */
    public Subscription getSubscription() {
        return subscription;
    }

    /** @return the owner's user id */
    public Long getUserId() {
        return userId;
    }

    /** @return INITIAL, RENEWAL or UPGRADE */
    public Kind getKind() {
        return kind;
    }

    /** @return the amount charged */
    public BigDecimal getAmount() {
        return amount;
    }

    /** @return the currency code */
    public String getCurrencyCode() {
        return currencyCode;
    }

    /** @return PAID or FAILED */
    public Outcome getOutcome() {
        return outcome;
    }

    /** @return when the charge happened */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
