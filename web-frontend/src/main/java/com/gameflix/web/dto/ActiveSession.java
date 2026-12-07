package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * One active play session, as {@code GET /api/v1/sessions} returns it.
 *
 * <p>Where it sits: {@code SubscriptionClient.listSessions} → {@code account.html} (with an End button).
 *
 * <p>Satisfies docs/SPEC.md sections 7 and 8 (account page sessions table; M-06).
 *
 * @param sessionId  the session's id
 * @param gameId     the game's id
 * @param gameTitle  the game's title
 * @param startedAt  when it started
 * @param lastSeenAt when it was last seen
 * @param profileId  the profile playing, or null (run 18)
 * @param device     the device description, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActiveSession(Long sessionId, Long gameId, String gameTitle, Instant startedAt, Instant lastSeenAt,
                            Long profileId, String device) {
}
