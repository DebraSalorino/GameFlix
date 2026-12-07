package com.gameflix.catalog.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A game's full record for administrators, with its tier schedule (docs/SPEC-R2.md section 6.6).
 *
 * @param gameId           the game's id
 * @param title            the title
 * @param slug             the URL name
 * @param shortDescription one line
 * @param longDescription  the full text
 * @param publisher        the publisher
 * @param developer        the developer
 * @param releaseDate      the release date
 * @param coverImage       the image URL
 * @param genres           genre names, A to Z
 * @param permittedRegions region codes, A to Z
 * @param licenseStart     the license start
 * @param licenseEnd       the license end
 * @param status           DRAFT, PUBLISHED or ARCHIVED
 * @param currentTier      the tier in effect now, or null
 * @param tierSchedule     every entry, oldest first
 */
public record AdminGameDetail(Long gameId, String title, String slug, String shortDescription, String longDescription,
                              String publisher, String developer, LocalDate releaseDate, String coverImage,
                              List<String> genres, List<String> permittedRegions, Instant licenseStart,
                              Instant licenseEnd, String status, Integer currentTier,
                              List<TierEntryResponse> tierSchedule) {
}
