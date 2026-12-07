package com.gameflix.catalog.dto;

import com.gameflix.catalog.GameStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/v1/admin/games/{gameId}/status} (docs/SPEC-R2.md section 6.6).
 *
 * @param status DRAFT, PUBLISHED or ARCHIVED (anything else is 400)
 */
public record GameStatusRequest(
        // @NotNull: must be present.
        @NotNull GameStatus status) {
}
