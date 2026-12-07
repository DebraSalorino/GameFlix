package com.gameflix.catalog.dto;

import java.util.List;

/**
 * One favorite as {@code GET /api/v1/favorites} returns it: the catalog summary fields plus
 * whether the game can still be seen (docs/SPEC-R2.md section 6.2).
 *
 * @param gameId           the game's id
 * @param title            the title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names, A to Z
 * @param tierRequired     the tier in effect, or null when the game has none
 * @param leavingSoon      true when the license ends within 14 days
 * @param available        false once the game has left the catalog (no longer visible)
 */
public record FavoriteResponse(Long gameId, String title, String shortDescription, String coverImage,
                               List<String> genres, Integer tierRequired, boolean leavingSoon,
                               boolean available) {
}
