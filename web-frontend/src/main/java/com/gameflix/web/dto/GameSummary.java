package com.gameflix.web.dto;

import com.gameflix.web.CoverResolver;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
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
 * @param coverImage       the stored cover address (CoverResolver turns it into the page's image)
 * @param genres           genre names
 * @param tierRequired     1, 2 or 3
 * @param leavingSoon      true when the license ends within 14 days
 * @param slug             the game's URL name, for its cover file (run 32; sent by Catalog since run 31)
 * @param leavingOn        the day the licence ends when the game is leaving soon, else null (run 33)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GameSummary(Long gameId, String title, String shortDescription, String coverImage,
                          List<String> genres, int tierRequired, boolean leavingSoon, String slug,
                          LocalDate leavingOn) {

    /**
     * The picture the page shows (run 32): the cover file, or a generated cover.
     *
     * @return the address for the page's img src
     */
    public String coverUrl() {
        return CoverResolver.cover(slug, coverImage);
    }
}
