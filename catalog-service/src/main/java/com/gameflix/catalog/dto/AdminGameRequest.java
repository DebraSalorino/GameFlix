package com.gameflix.catalog.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Body of creating ({@code POST}) or editing ({@code PUT}) a game as an administrator
 * (docs/SPEC-R2.md section 6.6). The limits match the {@code game} columns.
 *
 * @param title            the display title
 * @param slug             the URL name: lower-case words joined by single hyphens
 * @param shortDescription one line for the catalog grid
 * @param longDescription  the full text
 * @param publisher        the publisher's name
 * @param developer        the developer's name
 * @param releaseDate      the release date
 * @param coverImage       an image URL
 * @param genres           genre names, each one that exists
 * @param permittedRegions region codes (US, EU, UK)
 * @param licenseStart     the first moment the game may be shown
 * @param licenseEnd       the first moment it may no longer be shown (after the start)
 * @param initialTier      1 to 3; required to create, ignored when editing
 */
public record AdminGameRequest(
        // @NotBlank: present and not only spaces. @Size: at most this many characters.
        @NotBlank @Size(max = 120) String title,
        // @Pattern: "frost-harbor" yes; "Frost Harbor" or "frost--harbor" no.
        @NotBlank @Size(max = 120) @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$") String slug,
        @NotBlank @Size(max = 255) String shortDescription,
        @NotBlank String longDescription,
        @NotBlank @Size(max = 120) String publisher,
        @NotBlank @Size(max = 120) String developer,
        // @NotNull: must be present.
        @NotNull LocalDate releaseDate,
        @NotBlank @Size(max = 255) String coverImage,
        @NotNull List<String> genres,
        // @NotEmpty: at least one region.
        @NotEmpty List<@Pattern(regexp = "US|EU|UK") String> permittedRegions,
        @NotNull Instant licenseStart,
        @NotNull Instant licenseEnd,
        // @Min/@Max: between 1 and 3 when sent.
        @Min(1) @Max(3) Integer initialTier) {
}
