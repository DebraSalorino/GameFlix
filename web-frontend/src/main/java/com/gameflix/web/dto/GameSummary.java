package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * One game in the catalog grid, as Catalog's {@code GET /api/v1/games} returns it.
 *
 * <p>Where it sits: {@code CatalogClient} → {@link GamePage} → {@code index.html}.
 *
 * <p>Satisfies docs/SPEC.md sections 6 and 8 (catalog grid; M-03).
 *
 * @param gameId           the game's id
 * @param title            display title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names
 * @param tierRequired     1, 2 or 3
 * @param leavingSoon      true when the license ends within 14 days
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GameSummary(Long gameId, String title, String shortDescription, String coverImage,
                          List<String> genres, int tierRequired, boolean leavingSoon) {
}
