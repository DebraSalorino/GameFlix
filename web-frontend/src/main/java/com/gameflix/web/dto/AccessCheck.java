package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Subscription's answer to "could I play this game now, and why?" (run 34; shown on the game
 * page's "Your access" checklist from run 35).
 *
 * @param gameId     the game
 * @param allowed    true when every condition passes
 * @param reasonCode null when allowed, else the first failed condition's reason code
 * @param conditions the five conditions, in order
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccessCheck(Long gameId, boolean allowed, String reasonCode, List<AccessCheckCondition> conditions) {
}
