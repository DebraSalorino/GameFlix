package com.gameflix.web.dto;

import java.time.Instant;

/**
 * A game's next scheduled tier change, from Catalog's {@code GET /api/v1/games/{id}}
 * (docs/SPEC-R2.md section 6.1).
 *
 * @param tierRank      the tier the game will need
 * @param effectiveFrom when that starts
 */
public record UpcomingTierChange(int tierRank, Instant effectiveFrom) {
}
