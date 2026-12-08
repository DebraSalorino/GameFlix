package com.gameflix.web.dto;

import com.gameflix.web.CoverResolver;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.util.List;

/**
 * One visible game's details, as Catalog's {@code GET /api/v1/games/{gameId}} returns it.
 *
 * <p>Where it sits: {@code CatalogClient.getGame} → {@code CatalogPageController.gameDetail} →
 * {@code game.html}.
 *
 * <p>Satisfies docs/SPEC.md sections 6 and 8 (game detail page; M-03).
 *
 * @param gameId           the game's id
 * @param title            display title
 * @param shortDescription one line of text
 * @param coverImage       placeholder image URL
 * @param genres           genre names
 * @param tierRequired     1, 2 or 3
 * @param leavingSoon      true when the license ends within 14 days
 * @param longDescription  full text
 * @param publisher        publisher's name
 * @param developer        developer's name
 * @param releaseDate      release date
 * @param permittedRegions region codes where it may be played
 * @param upcomingTierChange the next scheduled tier change, or null (run 11)
 * @param leavingOn          the day the licence ends when the game is leaving soon, else null (run 35)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GameDetail(Long gameId, String title, String shortDescription, String coverImage,
                         List<String> genres, int tierRequired, boolean leavingSoon,
                         String longDescription, String publisher, String developer,
                         LocalDate releaseDate, List<String> permittedRegions,
                         UpcomingTierChange upcomingTierChange,
                         LocalDate leavingOn) {

    /**
     * The picture the page shows (run 32): the cover file, or a generated cover. This record has
     * no slug, so CoverResolver reads it from the cover address.
     *
     * @return the address for the page's img src
     */
    public String coverUrl() {
        return CoverResolver.cover(null, coverImage);
    }
}
