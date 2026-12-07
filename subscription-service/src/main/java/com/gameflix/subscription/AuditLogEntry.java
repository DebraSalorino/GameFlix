package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One row of the append-only audit log: who did what to which resource, when, from where, and
 * with what result.
 *
 * <p>Where it sits: created only by {@link AuditService#record} and saved through
 * {@link AuditLogRepository}; read back for {@code GET /api/v1/admin/audit}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 (the {@code audit_log} columns; REQ-ADM-024,
 * REQ-CMP-009, 010). SECURITY: append-only is enforced in code (D-73): every column is
 * {@code updatable = false}, so even if an entry were saved again Hibernate would never write
 * an UPDATE for it, and the repository offers no update or delete method.
 */
// @Entity: maps to a table. @Table: the table is audit_log (created by V2__audit_log.sql).
@Entity
@Table(name = "audit_log")
public class AuditLogEntry {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // updatable = false on every column: once written, a row never changes.
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    // Null for the system (a scheduled job).
    @Column(name = "actor_user_id", updatable = false)
    private Long actorUserId;

    @Column(name = "actor_role", nullable = false, updatable = false, length = 20)
    private String actorRole;

    // For example GAME_UPDATED or ACCOUNT_LOCKED.
    @Column(name = "action", nullable = false, updatable = false, length = 60)
    private String action;

    // For example GAME, with resourceId 42.
    @Column(name = "resource_type", nullable = false, updatable = false, length = 40)
    private String resourceType;

    @Column(name = "resource_id", updatable = false, length = 64)
    private String resourceId;

    // @Enumerated(STRING) with VARCHAR(20): the name is stored as text (rule E-4).
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, columnDefinition = "VARCHAR(20)")
    private AuditOutcome outcome;

    // The browser's address as forwarded by the frontend (X-Forwarded-For), or the caller's.
    @Column(name = "source_ip", updatable = false, length = 45)
    private String sourceIp;

    // The X-Correlation-Id of the request, so one click can be followed across services.
    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    // The changed fields before and after, as JSON text. Never a password, hash or token.
    @Column(name = "before_json", updatable = false, columnDefinition = "TEXT")
    private String beforeJson;

    @Column(name = "after_json", updatable = false, columnDefinition = "TEXT")
    private String afterJson;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected AuditLogEntry() {
    }

    /**
     * Creates a new, not-yet-saved entry. Only {@link AuditService#record} calls this.
     *
     * @param occurredAt    when it happened (UTC)
     * @param actorUserId   who did it, or null for the system
     * @param actorRole     the actor's role
     * @param action        what was done
     * @param resourceType  the kind of thing it was done to
     * @param resourceId    which one, or null
     * @param outcome       SUCCESS or DENIED
     * @param sourceIp      the caller's address, or null
     * @param correlationId the request's correlation id, or null
     * @param beforeJson    changed fields before, as JSON, or null
     * @param afterJson     changed fields after, as JSON, or null
     */
    public AuditLogEntry(Instant occurredAt, Long actorUserId, String actorRole, String action,
                         String resourceType, String resourceId, AuditOutcome outcome, String sourceIp,
                         String correlationId, String beforeJson, String afterJson) {
        this.occurredAt = occurredAt;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.outcome = outcome;
        this.sourceIp = sourceIp;
        this.correlationId = correlationId;
        this.beforeJson = beforeJson;
        this.afterJson = afterJson;
    }

    // The getters below are read by AuditService.listPage to build AuditEntryResponse
    // (docs/SPEC-R2.md section 3.2); there are no setters, because a row never changes.

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return when it happened */
    public Instant getOccurredAt() {
        return occurredAt;
    }

    /** @return who did it, or null for the system */
    public Long getActorUserId() {
        return actorUserId;
    }

    /** @return the actor's role */
    public String getActorRole() {
        return actorRole;
    }

    /** @return what was done */
    public String getAction() {
        return action;
    }

    /** @return the kind of resource */
    public String getResourceType() {
        return resourceType;
    }

    /** @return the resource's id, or null */
    public String getResourceId() {
        return resourceId;
    }

    /** @return SUCCESS or DENIED */
    public AuditOutcome getOutcome() {
        return outcome;
    }

    /** @return the caller's address, or null */
    public String getSourceIp() {
        return sourceIp;
    }

    /** @return the request's correlation id, or null */
    public String getCorrelationId() {
        return correlationId;
    }

    /** @return the changed fields before, as JSON, or null */
    public String getBeforeJson() {
        return beforeJson;
    }

    /** @return the changed fields after, as JSON, or null */
    public String getAfterJson() {
        return afterJson;
    }
}
