package com.gameflix.catalog.dto;

import java.time.Instant;

/**
 * One tier-schedule entry as administrators see it (docs/SPEC-R2.md section 6.6).
 *
 * @param entryId       the entry's id
 * @param tierRank      1 to 3
 * @param effectiveFrom when it takes effect
 */
public record TierEntryResponse(Long entryId, int tierRank, Instant effectiveFrom) {
}
