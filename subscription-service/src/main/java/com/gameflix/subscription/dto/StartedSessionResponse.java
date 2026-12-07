package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * The 201 body of a granted play request, for example
 * {@code {"sessionId":3,"gameId":5,"gameTitle":"Ember Wastes Run","startedAt":"2026-12-02T20:00:00Z"}}.
 *
 * <p>Where it sits: built by {@code EntitlementService.startSession}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (sessions 201; M-05).
 *
 * @param sessionId the new session's id
 * @param gameId    the game's id
 * @param gameTitle the game's title
 * @param startedAt when access was granted
 * @param heartbeatIntervalSeconds how often the page should send a heartbeat (60; run 18)
 */
public record StartedSessionResponse(Long sessionId, Long gameId, String gameTitle, Instant startedAt,
                                     int heartbeatIntervalSeconds) {
}
