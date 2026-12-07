package com.gameflix.web.dto;

import java.time.Instant;

/**
 * One tier-schedule entry of a game, for the administrator's game page (docs/SPEC-R2.md 6.6).
 *
 * @param entryId       the entry's id
 * @param tierRank      1 to 3
 * @param effectiveFrom when it takes effect
 */
public record TierEntry(Long entryId, int tierRank, Instant effectiveFrom) {
}
