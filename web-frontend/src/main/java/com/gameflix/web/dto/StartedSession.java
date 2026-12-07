package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * A granted play request, as {@code POST /api/v1/sessions} returns it (201).
 *
 * <p>Where it sits: {@code SubscriptionClient.startSession} → {@code play.html} ("Now playing").
 *
 * <p>Satisfies docs/SPEC.md sections 7 and 8 (play page; M-05).
 *
 * @param sessionId the new session's id
 * @param gameId    the game's id
 * @param gameTitle the game's title
 * @param startedAt when access was granted
 * @param heartbeatIntervalSeconds how often the page sends a heartbeat (run 18)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StartedSession(Long sessionId, Long gameId, String gameTitle, Instant startedAt,
                             int heartbeatIntervalSeconds) {
}
