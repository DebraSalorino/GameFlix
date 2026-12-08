package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * One play session in the data export (docs/SPEC-R2.md section 4.6), ended or not.
 *
 * @param sessionId  its id
 * @param gameId     the game
 * @param gameTitle  the game's title at the time
 * @param profileId  the profile that played, or null
 * @param device     the device description, or null
 * @param startedAt  when it started
 * @param lastSeenAt the last heartbeat
 * @param endedAt    when it ended, or null
 */
public record ExportSession(Long sessionId, Long gameId, String gameTitle, Long profileId, String device,
                            Instant startedAt, Instant lastSeenAt, Instant endedAt) {
}
