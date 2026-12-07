package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * One active play session in the list returned by {@code GET /api/v1/sessions}.
 *
 * <p>Where it sits: built by {@code EntitlementService.listActiveSessions}; shown on the
 * frontend's account page with an End button.
 *
 * <p>Satisfies docs/SPEC.md section 7 (sessions list; M-06).
 *
 * @param sessionId  the session's id
 * @param gameId     the game's id
 * @param gameTitle  the game's title
 * @param startedAt  when it started
 * @param lastSeenAt when it was last seen (the last heartbeat; rule E-6)
 * @param profileId  the profile playing, or null for older sessions (run 18)
 * @param device     the device description, or null
 */
public record ActiveSessionResponse(Long sessionId, Long gameId, String gameTitle, Instant startedAt, Instant lastSeenAt,
                                    Long profileId, String device) {
}
