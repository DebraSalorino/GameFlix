package com.gameflix.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One profile inside an account (for example "Kid"), in the table {@code profile}.
 *
 * <p>Where it sits: {@link ProfileService} creates, changes and deletes these rows through
 * {@link ProfileRepository}; the selected profile's id travels in the access token as
 * {@code profileId}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.1 ({@code profile} columns) and 4.4 (REQ-ACC-032 to 037).
 */
// @Entity: maps to a table. @Table: profile (created by V8__profile.sql).
@Entity
@Table(name = "profile")
public class Profile {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The account the profile belongs to; it never moves to another account.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // 1 to 30 characters, already trimmed (ProfileService checks).
    @Column(name = "name", nullable = false, length = 30)
    private String name;

    // One of the preset ids avatar-1 to avatar-8.
    @Column(name = "avatar_id", nullable = false, length = 20)
    private String avatarId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected Profile() {
    }

    /**
     * @param userId    the account
     * @param name      the profile's name, already trimmed
     * @param avatarId  one of avatar-1 to avatar-8
     * @param createdAt when it was created
     */
    public Profile(Long userId, String name, String avatarId, Instant createdAt) {
        this.userId = userId;
        this.name = name;
        this.avatarId = avatarId;
        this.createdAt = createdAt;
    }

    /**
     * Renames the profile and changes its avatar; the id stays (SPEC-R2 4.4: nothing is deleted).
     *
     * @param name     the new name, already trimmed
     * @param avatarId the new avatar
     */
    public void update(String name, String avatarId) {
        this.name = name;
        this.avatarId = avatarId;
    }

    /** @return the profile's id */
    public Long getId() {
        return id;
    }

    /** @return the account's id */
    public Long getUserId() {
        return userId;
    }

    /** @return the name */
    public String getName() {
        return name;
    }

    /** @return the avatar id */
    public String getAvatarId() {
        return avatarId;
    }

    /** @return when it was created */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
