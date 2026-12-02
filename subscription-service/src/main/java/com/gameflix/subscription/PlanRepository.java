package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link Plan} rows.
 *
 * <p>Where it sits: services → <b>repository</b> → database. Spring Data JPA writes the
 * implementation from the method names. Inherited methods used: {@code findById}, {@code count},
 * {@code saveAll}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (plans; the plan named in the TIER_TOO_LOW message).
 */
public interface PlanRepository extends JpaRepository<Plan, Long> {

    /**
     * @return all plans, cheapest tier first
     */
    List<Plan> findAllByOrderByTierRankAsc();

    /**
     * The lowest plan whose tier is at least the given one: the plan a game is "included with".
     *
     * @param tierRank the game's tier
     * @return that plan, or empty if no plan reaches the tier
     */
    Optional<Plan> findFirstByTierRankGreaterThanEqualOrderByTierRankAsc(int tierRank);
}
