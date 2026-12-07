package com.gameflix.catalog.dto;

/**
 * Body of {@code POST /api/v1/play-history}: the game that was just played (docs/SPEC-R2.md 6.3).
 *
 * @param gameId the game
 */
public record PlayHistoryRequest(Long gameId) {
}
