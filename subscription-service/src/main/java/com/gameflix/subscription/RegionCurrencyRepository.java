package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads and writes {@link RegionCurrency} rows; the key is the region code.
 *
 * <p>Where it sits: {@link SubscriptionService} → <b>repository</b> → database. Inherited methods
 * used: {@code findById} (by region code), {@code count}, {@code saveAll}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (currency from the token's region).
 */
public interface RegionCurrencyRepository extends JpaRepository<RegionCurrency, String> {
}
