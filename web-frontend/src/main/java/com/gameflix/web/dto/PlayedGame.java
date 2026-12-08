package com.gameflix.web.dto;

import com.gameflix.web.CoverResolver;

import java.time.Instant;

/**
 * One entry of the profile's play history, from Catalog's {@code GET /api/v1/play-history}
 * (docs/SPEC-R2.md section 6.3).
 *
 * @param gameId       the game
 * @param title        its title
 * @param coverImage   placeholder image URL
 * @param lastPlayedAt when the profile last played it
 * @param playCount    how many times
 * @param available    false once the game has left the catalog
 */
public record PlayedGame(Long gameId, String title, String coverImage, Instant lastPlayedAt, int playCount,
                         boolean available) {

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
