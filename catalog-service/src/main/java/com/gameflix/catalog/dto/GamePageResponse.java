package com.gameflix.catalog.dto;

import java.util.List;

/**
 * One page of search results, for example
 * {@code {"content":[...],"page":0,"size":12,"totalElements":9,"totalPages":1}}.
 *
 * <p>Where it sits: built by {@code GameService.searchGames} and returned by
 * {@code GameController.searchGames}.
 *
 * <p>Satisfies docs/SPEC.md section 6 (the 200 body of {@code GET /api/v1/games}).
 *
 * @param content       the games on this page
 * @param page          this page's number, starting at 0
 * @param size          the page size that was asked for
 * @param totalElements how many games matched in total
 * @param totalPages    how many pages there are at this size
 */
public record GamePageResponse(
        List<GameSummaryResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}
