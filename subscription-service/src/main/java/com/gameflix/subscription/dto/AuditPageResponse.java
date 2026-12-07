package com.gameflix.subscription.dto;

import java.util.List;

/**
 * One page of the audit log, for example
 * {@code {"content":[...],"page":0,"size":50,"totalElements":3,"totalPages":1}}.
 *
 * <p>Where it sits: returned by {@code GET /api/v1/admin/audit}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2.
 *
 * @param content       the entries on this page, newest first
 * @param page          this page's number, from 0
 * @param size          the page size asked for
 * @param totalElements entries in the whole log
 * @param totalPages    pages at this size
 */
public record AuditPageResponse(List<AuditEntryResponse> content, int page, int size, long totalElements, int totalPages) {
}
