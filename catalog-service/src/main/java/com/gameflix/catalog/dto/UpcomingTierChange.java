package com.gameflix.catalog.dto;

import java.time.Instant;

/**
 * The next scheduled tier change of a game, shown on its page as "Moves to {plan} on {date}"
 * (docs/SPEC-R2.md sections 6.1 and 8.2).
 *
 * @param tierRank      the tier the game will need
 * @param effectiveFrom when that starts
 */
public record UpcomingTierChange(int tierRank, Instant effectiveFrom) {
}
