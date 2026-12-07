package com.gameflix.web.dto;

import java.time.Instant;

/**
 * One audit row as a service returns it from {@code GET /api/v1/admin/audit} (docs/SPEC-R2.md
 * section 3.2). Read-only: the page only shows it.
 *
 * @param id            the row's id in its service
 * @param occurredAt    when it happened
 * @param actorUserId   who did it, or null for the system
 * @param actorRole     USER, ADMIN, SERVICE or SYSTEM
 * @param action        for example GAME_CREATED
 * @param resourceType  for example GAME
 * @param resourceId    the resource's id
 * @param outcome       SUCCESS or FAILURE
 * @param sourceIp      the caller's address, or null
 * @param correlationId the id shared by everything one request did, or null
 * @param beforeJson    the changed fields before, as JSON text, or null
 * @param afterJson     the changed fields after, as JSON text, or null
 */
public record AuditEntry(Long id, Instant occurredAt, Long actorUserId, String actorRole, String action,
                         String resourceType, String resourceId, String outcome, String sourceIp,
                         String correlationId, String beforeJson, String afterJson) {
}
