package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * The body of {@code PUT /api/v1/admin/accounts/{userId}/region}, for example {@code {"region":"UK"}}.
 *
 * @param region US, EU or UK
 */
public record RegionChangeRequest(
        // @NotNull and @Pattern: required, and exactly one of the three regions.
        @NotNull
        @Pattern(regexp = "US|EU|UK", message = "must be US, EU or UK")
        String region) {
}
