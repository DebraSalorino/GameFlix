package com.gameflix.catalog.dto;

import java.time.Instant;

/**
 * One favorite in the data export (docs/SPEC-R2.md section 4.6).
 *
 * @param profileId the profile it belongs to
 * @param gameId    the game
 * @param createdAt when it was added
 */
public record ExportFavorite(Long profileId, Long gameId, Instant createdAt) {
}
