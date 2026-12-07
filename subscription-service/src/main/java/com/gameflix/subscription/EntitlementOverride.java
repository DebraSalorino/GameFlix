package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A support override: until it expires, one user may play one game without the subscription and
 * tier conditions (table {@code entitlement_override}). The licensing window, the region and the
 * session limit still apply.
 *
 * <p>Where it sits: {@link EntitlementService} asks {@link EntitlementOverrideRepository} whether
 * one exists (rule E-3); administrators create them in run 21.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 7.1 and 7.8 (REQ-ADM-005, 021, 022; D-74).
 */
// @Entity: maps to a table. @Table: entitlement_override (created by V7__entitlement_override.sql).
@Entity
@Table(name = "entitlement_override")
public class EntitlementOverride {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @Column: names the table column and its rules (NOT NULL, length).
    // The user and game it is for (ids from Auth and Catalog; no foreign keys across services).
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "game_id", nullable = false, updatable = false)
    private Long gameId;

    // Why support granted it (shown to administrators and kept in the audit log).
    @Column(name = "reason", nullable = false, length = 200)
    private String reason;

    // The first moment it no longer counts.
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    // The administrator who created it.
    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected EntitlementOverride() {
    }

    /**
     * @param userId    the user who may play
     * @param gameId    the game
     * @param reason    why
     * @param expiresAt when it stops counting
     * @param createdBy the administrator's user id
     * @param createdAt when it was created
     */
    public EntitlementOverride(Long userId, Long gameId, String reason, Instant expiresAt, Long createdBy,
                               Instant createdAt) {
        this.userId = userId;
        this.gameId = gameId;
        this.reason = reason;
        this.expiresAt = expiresAt;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the user's id */
    public Long getUserId() {
        return userId;
    }

    /** @return the game's id */
    public Long getGameId() {
        return gameId;
    }

    /** @return why it was granted */
    public String getReason() {
        return reason;
    }

    /** @return when it stops counting */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /** @return the administrator's user id */
    public Long getCreatedBy() {
        return createdBy;
    }

    /** @return when it was created */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
