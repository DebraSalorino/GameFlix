package com.gameflix.catalog.dto;

import java.time.Instant;

/**
 * One row of the administrator's game list (docs/SPEC-R2.md section 6.6).
 *
 * @param gameId       the game's id
 * @param title        the title
 * @param slug         the URL name
 * @param status       DRAFT, PUBLISHED or ARCHIVED
 * @param licenseStart the license start
 * @param licenseEnd   the license end
 * @param currentTier  the tier in effect now, or null
 */
public record AdminGameSummary(Long gameId, String title, String slug, String status, Instant licenseStart,
                               Instant licenseEnd, Integer currentTier) {
}
