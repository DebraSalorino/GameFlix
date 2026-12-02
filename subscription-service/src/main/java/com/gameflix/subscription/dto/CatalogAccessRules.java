package com.gameflix.subscription.dto;

import java.time.Instant;
import java.util.List;

/**
 * The answer of the Catalog Service's {@code GET /api/v1/games/{gameId}/access-rules}, read by
 * {@code CatalogClient}. Same fields as Catalog's {@code AccessRulesResponse}.
 *
 * <p>Where it sits: {@code EntitlementService} → {@code CatalogClient} → Catalog (HTTP) → this
 * record → the five access conditions.
 *
 * <p>Satisfies docs/SPEC.md section 7 ("Fetch the game's access rules from Catalog").
 *
 * @param gameId           the game's id
 * @param title            the game's title
 * @param tierRank         the plan tier the game needs
 * @param licenseStart     start of the licensing window (included)
 * @param licenseEnd       end of the licensing window (excluded)
 * @param permittedRegions region codes where the game may be played
 */
public record CatalogAccessRules(
        Long gameId,
        String title,
        int tierRank,
        Instant licenseStart,
        Instant licenseEnd,
        List<String> permittedRegions) {
}
