package com.gameflix.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * How often one profile has played one game, and when (table {@code play_history}).
 *
 * <p>Where it sits: {@link PlayHistoryService} creates and updates these rows through
 * {@link PlayHistoryRepository}; the totals per game also rank "Popular on GameFlix".
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.3 (REQ-CAT-007, 008, 019).
 */
// @Entity: maps to a table. @Table: play_history (created by V5__play_history.sql).
@Entity
@Table(name = "play_history")
public class PlayHistory {

    /**
     * The composite primary key: one row per profile and game.
     *
     * @param profileId the profile (from the token's {@code profileId})
     * @param gameId    the game
     */
    // @Embeddable: these two columns are stored inside the row and together form its key.
    @Embeddable
    public record Key(@Column(name = "profile_id") Long profileId, @Column(name = "game_id") Long gameId) {
    }

    // @EmbeddedId: the primary key is the Key record above (two columns).
    @EmbeddedId
    private Key id;

    // The account; every query also filters on it.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "first_played_at", nullable = false, updatable = false)
    private Instant firstPlayedAt;

    // The list is ordered by this, newest first.
    @Column(name = "last_played_at", nullable = false)
    private Instant lastPlayedAt;

    @Column(name = "play_count", nullable = false)
    private int playCount;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected PlayHistory() {
    }

    /**
     * The first play of a game by a profile.
     *
     * @param profileId     the profile
     * @param gameId        the game
     * @param userId        the profile's account
     * @param firstPlayedAt when it was played
     */
    public PlayHistory(Long profileId, Long gameId, Long userId, Instant firstPlayedAt) {
        this.id = new Key(profileId, gameId);
        this.userId = userId;
        this.firstPlayedAt = firstPlayedAt;
        this.lastPlayedAt = firstPlayedAt;
        this.playCount = 1;
    }

    /**
     * Counts one more play.
     *
     * @param when the moment of this play
     */
    public void recordPlay(Instant when) {
        this.playCount = this.playCount + 1;
        this.lastPlayedAt = when;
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

    /** @return when the profile first played the game */
    public Instant getFirstPlayedAt() {
        return firstPlayedAt;
    }

    /** @return when the profile last played the game */
    public Instant getLastPlayedAt() {
        return lastPlayedAt;
    }

    /** @return how many times the profile has played it */
    public int getPlayCount() {
        return playCount;
    }
}
