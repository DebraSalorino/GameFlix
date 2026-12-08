package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Which currency a region pays in, for example EU → EUR. One row of the table
 * {@code region_currency}.
 *
 * <p>Where it sits: {@link SubscriptionService} → {@link RegionCurrencyRepository} → database,
 * when showing plan prices and when creating a subscription.
 *
 * <p>Satisfies docs/SPEC.md section 7 (table {@code region_currency}: region_code key,
 * currency_code; US → USD, EU → EUR, UK → GBP; no conversion).
 */
@Entity
@Table(name = "region_currency")
public class RegionCurrency {

    // The region code itself is the primary key; it is not generated.
    @Id
    @Column(name = "region_code", length = 2)
    private String regionCode;

    // ISO 4217 currency code, for example "GBP".
    @Column(name = "currency_code", nullable = false, length = 3)
    private String currencyCode;

    // A readable name, for example "the United Kingdom" (run 34; may be null).
    @Column(name = "display_name", length = 40)
    private String displayName;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected RegionCurrency() {
    }

    /**
     * @param regionCode   "US", "EU" or "UK"
     * @param currencyCode "USD", "EUR" or "GBP"
     * @param displayName  for example "the European Union"
     */
    public RegionCurrency(String regionCode, String currencyCode, String displayName) {
        this.regionCode = regionCode;
        this.currencyCode = currencyCode;
        this.displayName = displayName;
    }

    /** @return the region code */
    public String getRegionCode() {
        return regionCode;
    }

    /** @return the currency code */
    public String getCurrencyCode() {
        return currencyCode;
    }

    /** @return the readable name, or null when the row has none */
    public String getDisplayName() {
        return displayName;
    }
}
