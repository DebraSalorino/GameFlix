package com.gameflix.catalog.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * The full description of one visible game, returned by {@code GET /api/v1/games/{gameId}}.
 *
 * <p>Where it sits: built by {@code GameService.getVisibleGame} and returned by
 * {@code GameController.getGame}.
 *
 * <p>Satisfies docs/SPEC.md section 6 ("summary fields plus longDescription, publisher,
 * developer, releaseDate, permittedRegions").
 *
 * @param gameId           the game's id
 * @param title            the display title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names, A to Z
 * @param tierRequired     the plan tier needed to play: 1, 2 or 3
 * @param leavingSoon      true when the license ends within the next 14 days
 * @param longDescription  the full text
 * @param publisher        the publisher's name
 * @param developer        the developer's name
 * @param releaseDate      the release date, written as "2026-05-14"
 * @param permittedRegions region codes where the game may be played, A to Z
 * @param upcomingTierChange the next scheduled tier change, or null (docs/SPEC-R2.md 6.1)
 * @param leavingOn        the day the licence ends when the game is leaving soon, else null (run 35)
 */
public record GameDetailResponse(
        Long gameId,
        String title,
        String shortDescription,
        String coverImage,
        List<String> genres,
        int tierRequired,
        boolean leavingSoon,
        String longDescription,
        String publisher,
        String developer,
        LocalDate releaseDate,
        List<String> permittedRegions,
        UpcomingTierChange upcomingTierChange,
        LocalDate leavingOn) {
}
