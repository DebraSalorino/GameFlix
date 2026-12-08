package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One condition of Subscription's access explanation (run 34's {@code GET /api/v1/access-check};
 * shown on the game page from run 35).
 *
 * @param key    SUBSCRIPTION, PLAN, AVAILABILITY, REGION or SESSIONS
 * @param passed true when it allows playing
 * @param detail one line, for example "Premium covers this game"
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccessCheckCondition(String key, boolean passed, String detail) {
}
