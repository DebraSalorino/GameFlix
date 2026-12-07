package com.gameflix.catalog.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The query parameters of {@code GET /api/v1/games}, for example
 * {@code ?q=keep&genre=Puzzle&tier=1&region=US&page=0&size=12}. Every parameter is optional.
 *
 * <p>Where it sits: Spring copies the query parameters into this record (matching them by name)
 * before {@code GameController.searchGames} runs; {@code @Valid} there checks the rules below, and
 * a broken rule becomes 400 {@code {"message":"Invalid input","errors":{...}}}.
 *
 * <p>Satisfies docs/SPEC.md section 6 (search parameters) and section 4 ("Validate all input with
 * Bean Validation on request records").
 *
 * @param q      search text, scored against titles (start, contains, word starts, typos;
 *               docs/SPEC-R2.md section 6.4); blank means no search
 * @param genre  a genre name, for example "Puzzle"
 * @param tier   1, 2 or 3: only games available at this plan tier (their tier is at most this)
 * @param region US, EU or UK: only games playable there
 * @param page   which page, starting at 0 (default 0)
 * @param size   games per page, 1 to 48 (default 12)
 */
public record GameSearchParams(
        // @Size(max): limits the length, so nobody can send a megabyte of search text.
        @Size(max = 100)
        String q,

        @Size(max = 50)
        String genre,

        // @Min / @Max: the number must lie in this range. Null (not sent) passes.
        @Min(1)
        @Max(3)
        Integer tier,

        // @Pattern: must be exactly one of the three region codes.
        @Pattern(regexp = "US|EU|UK", message = "must be US, EU or UK")
        String region,

        @Min(0)
        Integer page,

        @Min(1)
        @Max(48)
        Integer size) {
}
