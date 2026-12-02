package com.gameflix.catalog.dto;

import java.util.List;

/**
 * One game in the catalog grid, for example
 * {@code {"gameId":2,"title":"Lantern Keep","shortDescription":"...","coverImage":"https://...",
 * "genres":["Puzzle"],"tierRequired":1,"leavingSoon":false}}.
 *
 * <p>Where it sits: built by {@code GameService} and returned inside {@link GamePageResponse}.
 *
 * <p>Satisfies docs/SPEC.md section 6 ("summary = gameId, title, shortDescription, coverImage,
 * genres, tierRequired, leavingSoon") and section 4 (never return a JPA entity).
 *
 * @param gameId           the game's id
 * @param title            the display title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names, A to Z
 * @param tierRequired     the plan tier needed to play: 1, 2 or 3
 * @param leavingSoon      true when the license ends within the next 14 days
 */
public record GameSummaryResponse(
        Long gameId,
        String title,
        String shortDescription,
        String coverImage,
        List<String> genres,
        int tierRequired,
        boolean leavingSoon) {
}
