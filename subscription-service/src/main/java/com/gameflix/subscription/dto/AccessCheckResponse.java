package com.gameflix.subscription.dto;

import java.util.List;

/**
 * The answer of {@code GET /api/v1/access-check?gameId=} (run 34): what a play request would
 * decide now, and all five conditions.
 *
 * @param gameId     the game
 * @param allowed    true when every condition passes
 * @param reasonCode null when allowed, else the reason code of the first failed condition
 * @param conditions the five conditions in the order of docs/SPEC.md section 7
 */
public record AccessCheckResponse(Long gameId, boolean allowed, String reasonCode, List<AccessCondition> conditions) {
}
