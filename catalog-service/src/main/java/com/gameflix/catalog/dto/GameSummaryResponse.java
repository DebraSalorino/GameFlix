package com.gameflix.catalog.dto;

import java.time.LocalDate;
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
 * @param slug             the game's URL name, for example "ember-wastes-run" (run 31; the web
 *                         frontend finds the cover file by it)
 * @param leavingOn        the license end's date (UTC) when leaving soon, else null (run 31; the
 *                         catalog shows "Leaves Dec 21")
 */
public record GameSummaryResponse(
        Long gameId,
        String title,
        String shortDescription,
        String coverImage,
        List<String> genres,
        int tierRequired,
        boolean leavingSoon,
        String slug,
        LocalDate leavingOn) {
}
