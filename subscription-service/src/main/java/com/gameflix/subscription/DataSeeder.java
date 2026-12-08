package com.gameflix.subscription;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Fills empty plan and region tables at startup.
 *
 * <p>Where it sits: Spring runs it once after startup; it writes through {@link PlanRepository}
 * and {@link RegionCurrencyRepository}. Each table is left alone if it already has rows.
 *
 * <p>Satisfies docs/SPEC.md section 7, "Seed" (Essential, Premium, Ultimate; US→USD, EU→EUR,
 * UK→GBP; REQ-SUB-004 annual Ultimate 199.99) and section 4 ("one DataSeeder class per service"), M-07.
 */
// @Component: Spring creates one instance; as an ApplicationRunner its run() is called at startup.
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final PlanRepository planRepository;
    private final RegionCurrencyRepository regionCurrencyRepository;

    /**
     * @param planRepository           writes plans
     * @param regionCurrencyRepository writes region currencies
     */
    public DataSeeder(PlanRepository planRepository, RegionCurrencyRepository regionCurrencyRepository) {
        this.planRepository = planRepository;
        this.regionCurrencyRepository = regionCurrencyRepository;
    }

    /**
     * Inserts the three plans and three regions if their tables are empty.
     *
     * @param args the command-line arguments (not used)
     */
    @Override
    public void run(ApplicationArguments args) {
        if (planRepository.count() == 0) {
            // new BigDecimal("9.99"): built from text so the value is exactly 9.99.
            planRepository.saveAll(List.of(
                    new Plan("Essential", 1, 1, new BigDecimal("9.99"), new BigDecimal("99.99")),
                    new Plan("Premium", 2, 2, new BigDecimal("14.99"), new BigDecimal("149.99")),
                    new Plan("Ultimate", 3, 3, new BigDecimal("19.99"), new BigDecimal("199.99"))));
            log.info("Seeded 3 plans.");
        }

        if (regionCurrencyRepository.count() == 0) {
            regionCurrencyRepository.saveAll(List.of(
                    new RegionCurrency("US", "USD", "the United States"),
                    new RegionCurrency("EU", "EUR", "the European Union"),
                    new RegionCurrency("UK", "GBP", "the United Kingdom")));
            log.info("Seeded 3 region currencies.");
        }
    }
}
