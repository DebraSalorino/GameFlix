package com.gameflix.web.dto;

import java.util.List;

/**
 * One favorite from Catalog's {@code GET /api/v1/favorites} (docs/SPEC-R2.md section 6.2).
 *
 * @param gameId           the game's id
 * @param title            the title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names
 * @param tierRequired     the tier in effect, or null
 * @param leavingSoon      true when the license ends within 14 days
 * @param available        false once the game has left the catalog
 */
public record FavoriteGame(Long gameId, String title, String shortDescription, String coverImage,
                           List<String> genres, Integer tierRequired, boolean leavingSoon, boolean available) {
}
