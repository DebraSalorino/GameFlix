package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * One audit log entry as an administrator sees it.
 *
 * <p>Where it sits: built by {@code AuditService.listPage} inside {@link AuditPageResponse}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 (every column of {@code audit_log}).
 *
 * @param id            the entry's id
 * @param occurredAt    when it happened (UTC)
 * @param actorUserId   who did it, or null for the system
 * @param actorRole     USER, ADMIN, SERVICE or SYSTEM
 * @param action        what was done
 * @param resourceType  the kind of resource
 * @param resourceId    which one, or null
 * @param outcome       SUCCESS or DENIED
 * @param sourceIp      the caller's address, or null
 * @param correlationId the request's correlation id, or null
 * @param beforeJson    changed fields before, as JSON text, or null
 * @param afterJson     changed fields after, as JSON text, or null
 */
public record AuditEntryResponse(
        Long id,
        Instant occurredAt,
        Long actorUserId,
        String actorRole,
        String action,
        String resourceType,
        String resourceId,
        String outcome,
        String sourceIp,
        String correlationId,
        String beforeJson,
        String afterJson) {
}
