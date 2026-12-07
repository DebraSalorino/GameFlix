package com.gameflix.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * One refresh token, stored only as its SHA-256 hash, in the table {@code refresh_token}.
 *
 * <p>Where it sits: {@link RefreshTokenService} creates, uses and revokes these rows through
 * {@link RefreshTokenRepository}. Every token of one sign-in shares a {@code familyId}: refreshing
 * marks the old token used and issues a new one in the same family; reusing a used token revokes
 * the whole family (a sign that the token was stolen).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.1 ({@code refresh_token} columns) and 4.3
 * (REQ-SEC-003 to 005; ADR-006).
 */
// @Entity: maps to a table. @Table: refresh_token (created by V5__refresh_token.sql).
@Entity
@Table(name = "refresh_token")
public class RefreshToken {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The account this token signs in (foreign key to users.id in the same schema).
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // A random UUID shared by every token of one sign-in.
    @Column(name = "family_id", nullable = false, updatable = false, length = 36)
    private String familyId;

    // SECURITY: the SHA-256 of the token, 64 hex characters. The token itself is never stored,
    // so a copy of this table cannot be used to sign in.
    @Column(name = "token_hash", nullable = false, updatable = false, columnDefinition = "CHAR(64)")
    private String tokenHash;

    // The profile chosen for this sign-in, copied into each rotated token. It changes when a
    // profile is selected or deleted (run 09).
    @Column(name = "selected_profile_id")
    private Long selectedProfileId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    // Set when the token is exchanged for a new one; a second use means theft.
    @Column(name = "used_at")
    private Instant usedAt;

    // Set when the family is revoked (reuse detected, logout, password change).
    @Column(name = "revoked_at")
    private Instant revokedAt;

    // @Version: optimistic locking (V6, run 06 review). Of two requests that mark the same token
    // used at the same moment, only the first save succeeds; the second is treated as reuse.
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected RefreshToken() {
    }

    /**
     * Creates a new, unused token row. Only {@link RefreshTokenService#issue} calls this.
     *
     * @param userId            the account
     * @param familyId          the sign-in family
     * @param tokenHash         SHA-256 hex of the token
     * @param selectedProfileId the selected profile, or null
     * @param createdAt         when it was issued
     * @param expiresAt         when it stops working
     */
    public RefreshToken(Long userId, String familyId, String tokenHash, Long selectedProfileId,
                        Instant createdAt, Instant expiresAt) {
        this.userId = userId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.selectedProfileId = selectedProfileId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /**
     * Records that the token was exchanged for a new one.
     *
     * @param when the moment of the exchange
     */
    public void markUsed(Instant when) {
        this.usedAt = when;
    }

    /**
     * Remembers the profile chosen for this sign-in (docs/SPEC-R2.md section 4.4).
     *
     * @param profileId the selected profile
     */
    public void selectProfile(Long profileId) {
        this.selectedProfileId = profileId;
    }

    /**
     * Makes the token unusable.
     *
     * @param when the moment of revocation
     */
    public void revoke(Instant when) {
        this.revokedAt = when;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the account's id */
    public Long getUserId() {
        return userId;
    }

    /** @return the sign-in family */
    public String getFamilyId() {
        return familyId;
    }

    /** @return the SHA-256 hex of the token */
    public String getTokenHash() {
        return tokenHash;
    }

    /** @return the selected profile, or null */
    public Long getSelectedProfileId() {
        return selectedProfileId;
    }

    /** @return when it was issued */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return when it stops working */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /** @return when it was used, or null */
    public Instant getUsedAt() {
        return usedAt;
    }

    /** @return when it was revoked, or null */
    public Instant getRevokedAt() {
        return revokedAt;
    }
}
