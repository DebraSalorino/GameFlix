package com.gameflix.catalog.dto;

import java.time.Instant;
import java.util.List;

/**
 * The facts the Subscription Service needs to decide whether someone may play a game, returned
 * by {@code GET /api/v1/games/{gameId}/access-rules}, for example
 * {@code {"gameId":5,"title":"Ember Wastes","tierRank":2,"licenseStart":"2026-01-01T00:00:00Z",
 * "licenseEnd":"2026-12-09T00:00:00Z","permittedRegions":["EU","UK","US"]}}.
 *
 * <p>Where it sits: built by {@code GameService.getAccessRules}; read by the Subscription
 * Service's {@code CatalogClient}.
 *
 * <p>Satisfies docs/SPEC.md section 6 (access-rules endpoint) and M-05.
 *
 * @param gameId           the game's id
 * @param title            the display title (Subscription stores it on the play session)
 * @param tierRank         the plan tier needed, from {@code GameService.currentTierRank} (E-2)
 * @param licenseStart     start of the licensing window (included)
 * @param licenseEnd       end of the licensing window (excluded)
 * @param permittedRegions region codes where the game may be played, A to Z
 */
public record AccessRulesResponse(
        Long gameId,
        String title,
        int tierRank,
        Instant licenseStart,
        Instant licenseEnd,
        List<String> permittedRegions) {
}
