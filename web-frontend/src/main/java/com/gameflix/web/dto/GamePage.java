package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * One page of catalog search results.
 *
 * <p>Where it sits: {@code CatalogClient.searchGames} → {@code CatalogPageController.home} →
 * {@code index.html}.
 *
 * <p>Satisfies docs/SPEC.md sections 6 and 8 (paging; M-03).
 *
 * @param content       the games on this page
 * @param page          page number, from 0
 * @param size          page size
 * @param totalElements games matched in total
 * @param totalPages    number of pages
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GamePage(List<GameSummary> content, int page, int size, long totalElements, int totalPages) {
}
