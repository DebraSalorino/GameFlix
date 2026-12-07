package com.gameflix.catalog.dto;

import java.util.List;

/**
 * One page of the administrator's game list (docs/SPEC-R2.md section 6.6).
 *
 * @param content       the games on this page
 * @param page          the page number, from 0
 * @param size          the page size
 * @param totalElements how many games there are
 * @param totalPages    how many pages
 */
public record AdminGamePageResponse(List<AdminGameSummary> content, int page, int size, long totalElements,
                                    int totalPages) {
}
