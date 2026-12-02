package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;

/**
 * One subscription plan (Essential, Premium or Ultimate), stored as a row of the table {@code plan}.
 *
 * <p>Where it sits: controller → service → {@link PlanRepository} → <b>database</b>. A
 * {@link Subscription} points to its plan.
 *
 * <p>Satisfies docs/SPEC.md section 7 (table {@code plan}: id, name unique, tier_rank,
 * concurrent_sessions, monthly_price, annual_price) and M-04.
 */
// @Entity: maps to a table. @Table: names it and declares the unique plan name.
@Entity
@Table(name = "plan", uniqueConstraints = @UniqueConstraint(name = "uk_plan_name", columnNames = "name"))
public class Plan {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    // 1 Essential, 2 Premium, 3 Ultimate: a plan includes every game whose tier is at most this.
    @Column(name = "tier_rank", nullable = false)
    private int tierRank;

    // How many play sessions may be active at the same time.
    @Column(name = "concurrent_sessions", nullable = false)
    private int concurrentSessions;

    // BigDecimal: exact decimal money (a double would store 9.99 as 9.9900000000000002...).
    // precision 10, scale 2: up to 10 digits, 2 of them after the point (DECIMAL(10,2)).
    @Column(name = "monthly_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal monthlyPrice;

    @Column(name = "annual_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal annualPrice;

    /** Empty constructor that JPA needs to build a Plan when it loads a row. */
    protected Plan() {
    }

    /**
     * Creates a new, not-yet-saved plan. Used by {@link DataSeeder} and the tests.
     *
     * @param name               display name
     * @param tierRank           1, 2 or 3
     * @param concurrentSessions sessions allowed at once
     * @param monthlyPrice       price per month (same number in every currency)
     * @param annualPrice        price per year
     */
    public Plan(String name, int tierRank, int concurrentSessions, BigDecimal monthlyPrice, BigDecimal annualPrice) {
        this.name = name;
        this.tierRank = tierRank;
        this.concurrentSessions = concurrentSessions;
        this.monthlyPrice = monthlyPrice;
        this.annualPrice = annualPrice;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the display name, for example "Premium" */
    public String getName() {
        return name;
    }

    /** @return 1, 2 or 3 */
    public int getTierRank() {
        return tierRank;
    }

    /** @return how many sessions may be active at once */
    public int getConcurrentSessions() {
        return concurrentSessions;
    }

    /** @return the monthly price */
    public BigDecimal getMonthlyPrice() {
        return monthlyPrice;
    }

    /** @return the annual price */
    public BigDecimal getAnnualPrice() {
        return annualPrice;
    }
}
