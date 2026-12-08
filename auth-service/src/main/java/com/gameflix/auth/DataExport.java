package com.gameflix.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One data export: the account's data as JSON text, downloadable once with a secret link.
 *
 * <p>Where it sits: created and read by {@link DataExportService}; stored in table
 * {@code data_export} (V9__data_export.sql).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 3.1 and 4.6.
 */
// @Entity: a row of a table. @Table: which table.
@Entity
@Table(name = "data_export")
public class DataExport {

    // @Id + @GeneratedValue(IDENTITY): MySQL's AUTO_INCREMENT gives the id.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // SECURITY: only the SHA-256 of the download token, never the token itself.
    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    // The whole export document as JSON text.
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "longtext")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    // When it was downloaded; null until then. A link works once.
    @Column(name = "used_at")
    private Instant usedAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected DataExport() {
    }

    /**
     * @param userId    the account
     * @param tokenHash the SHA-256 hex of the download token
     * @param payload   the document as JSON text
     * @param createdAt when it was made
     * @param expiresAt when the link stops working
     */
    public DataExport(Long userId, String tokenHash, String payload, Instant createdAt, Instant expiresAt) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.payload = payload;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** @param when the moment of the download; the link no longer works afterwards */
    public void markUsed(Instant when) {
        this.usedAt = when;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the account */
    public Long getUserId() {
        return userId;
    }

    /** @return the SHA-256 hex of the download token */
    public String getTokenHash() {
        return tokenHash;
    }

    /** @return the document as JSON text */
    public String getPayload() {
        return payload;
    }

    /** @return when it was made */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return when the link stops working */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /** @return when it was downloaded, or null */
    public Instant getUsedAt() {
        return usedAt;
    }
}
