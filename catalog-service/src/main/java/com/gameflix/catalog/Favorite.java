package com.gameflix.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One favorite: "this profile likes this game" (table {@code favorite}).
 *
 * <p>Where it sits: {@link FavoriteService} creates, lists and deletes these rows through
 * {@link FavoriteRepository}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.2 (profile_id and game_id as the composite key, user_id,
 * created_at; REQ-CAT-012, 013).
 */
// @Entity: maps to a table. @Table: favorite (created by V4__favorite.sql).
@Entity
@Table(name = "favorite")
public class Favorite {

    /**
     * The composite primary key: a profile can favorite a game only once.
     *
     * @param profileId the profile (from the token's {@code profileId})
     * @param gameId    the game
     */
    // @Embeddable: these two columns are stored inside the favorite row and together form its key.
    @Embeddable
    public record Key(@Column(name = "profile_id") Long profileId, @Column(name = "game_id") Long gameId) {
    }

    // @EmbeddedId: the primary key is the Key record above (two columns).
    @EmbeddedId
    private Key id;

    // The account; every query also filters on it, so one account never sees another's rows.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // When the game was added; the list shows the newest first.
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected Favorite() {
    }

    /**
     * @param profileId the profile
     * @param gameId    the game
     * @param userId    the profile's account
     * @param createdAt when it was added
     */
    public Favorite(Long profileId, Long gameId, Long userId, Instant createdAt) {
        this.id = new Key(profileId, gameId);
        this.userId = userId;
        this.createdAt = createdAt;
    }

    /** @return the composite key */
    public Key getId() {
        return id;
    }

    /** @return the profile */
    public Long getProfileId() {
        return id.profileId();
    }

    /** @return the game */
    public Long getGameId() {
        return id.gameId();
    }

    /** @return the account */
    public Long getUserId() {
        return userId;
    }

    /** @return when it was added */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
