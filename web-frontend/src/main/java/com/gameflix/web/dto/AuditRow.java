package com.gameflix.web.dto;

/**
 * One row of the merged audit page.
 *
 * @param service               "Auth", "Catalog" or "Subscription"
 * @param entry                 the row
 * @param sameRequestAsPrevious true when its correlation id is the same as the row just above
 */
public record AuditRow(String service, AuditEntry entry, boolean sameRequestAsPrevious) {
}
