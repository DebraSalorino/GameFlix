package com.gameflix.subscription.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * The JSON body of {@code POST /api/v1/sessions}: {@code {"gameId":5}}.
 *
 * <p>Where it sits: Spring builds it; {@code @Valid} checks it; then
 * {@code EntitlementService.startSession} runs the access decision for this game.
 *
 * <p>Satisfies docs/SPEC.md section 7 (play request; M-05).
 *
 * @param gameId the Catalog id of the game to play
 */
public record StartSessionRequest(
        // @Positive: must be greater than zero (ids start at 1).
        @NotNull
        @Positive
        Long gameId) {
}
