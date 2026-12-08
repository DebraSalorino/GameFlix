package com.gameflix.catalog.dto;

import java.time.Instant;

/**
 * One play-history row in the data export (docs/SPEC-R2.md section 4.6).
 *
 * @param profileId     the profile that played
 * @param gameId        the game
 * @param firstPlayedAt the first play
 * @param lastPlayedAt  the latest play
 * @param playCount     how many plays
 */
public record ExportPlay(Long profileId, Long gameId, Instant firstPlayedAt, Instant lastPlayedAt, int playCount) {
}
