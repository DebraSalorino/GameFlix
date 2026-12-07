package com.gameflix.web.dto;

import java.time.Instant;

/**
 * One entry of the profile's play history, from Catalog's {@code GET /api/v1/play-history}
 * (docs/SPEC-R2.md section 6.3).
 *
 * @param gameId       the game
 * @param title        its title
 * @param coverImage   placeholder image URL
 * @param lastPlayedAt when the profile last played it
 * @param playCount    how many times
 * @param available    false once the game has left the catalog
 */
public record PlayedGame(Long gameId, String title, String coverImage, Instant lastPlayedAt, int playCount,
                         boolean available) {
}
