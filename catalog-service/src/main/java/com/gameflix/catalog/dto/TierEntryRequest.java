package com.gameflix.catalog.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * Body of adding or changing a tier-schedule entry (docs/SPEC-R2.md section 6.6).
 *
 * @param tierRank      1 to 3
 * @param effectiveFrom when it takes effect; must be in the future
 */
public record TierEntryRequest(
        // @NotNull + @Min/@Max: a tier between 1 and 3 must be sent.
        @NotNull @Min(1) @Max(3) Integer tierRank,
        @NotNull Instant effectiveFrom) {
}
