package com.gameflix.web.dto;

import java.util.List;

/**
 * One page of a service's audit log.
 *
 * @param content       the rows, newest first
 * @param page          the page number, from 0
 * @param size          rows per page
 * @param totalElements rows in the whole log
 * @param totalPages    pages in the whole log
 */
public record AuditPage(List<AuditEntry> content, int page, int size, long totalElements, int totalPages) {
}
