package com.gameflix.web.dto;

import java.util.List;

/**
 * Audit rows that came from one request, shown together under one heading on the audit page
 * (run 37; docs/SPEC-R2.md section 8.3).
 *
 * @param correlationId the request's correlation id, or null for a row without one
 * @param rows          one or more rows, in the page's order (newest first)
 */
public record AuditGroup(String correlationId, List<AuditRow> rows) {
}
