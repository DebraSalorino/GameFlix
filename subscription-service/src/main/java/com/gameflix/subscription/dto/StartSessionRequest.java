package com.gameflix.subscription.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * The JSON body of {@code POST /api/v1/sessions}: {@code {"gameId":5}}.
 *
 * <p>Where it sits: Spring builds it; {@code @Valid} checks it; then
 * {@code EntitlementService.startSession} runs the access decision for this game.
 *
 * <p>Satisfies docs/SPEC.md section 7 (play request; M-05).
 *
 * @param gameId the Catalog id of the game to play
 * @param device optional short description such as "Chrome on macOS" (run 18)
 */
public record StartSessionRequest(
        // @Positive: must be greater than zero (ids start at 1).
        @NotNull
        @Positive
        Long gameId,
        // @Size(max = 200): an optional short device description, at most 200 characters.
        @Size(max = 200)
        String device) {
}
