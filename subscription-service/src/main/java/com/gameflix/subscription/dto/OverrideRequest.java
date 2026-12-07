package com.gameflix.subscription.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * The body of {@code POST /api/v1/admin/overrides}, for example
 * {@code {"userId":12,"gameId":9,"reason":"Goodwill after outage","expiresAt":"2026-12-20T00:00:00Z"}}.
 * That the expiry is in the future is checked by the service, with the injected clock.
 *
 * @param userId    the user who may play
 * @param gameId    the game
 * @param reason    why, 5 to 200 characters
 * @param expiresAt when it stops counting
 */
public record OverrideRequest(
        // @NotNull: the field must be present.
        @NotNull Long userId,
        @NotNull Long gameId,
        // @NotBlank and @Size: a real reason, short enough for the column.
        @NotBlank @Size(min = 5, max = 200) String reason,
        @NotNull Instant expiresAt) {
}
