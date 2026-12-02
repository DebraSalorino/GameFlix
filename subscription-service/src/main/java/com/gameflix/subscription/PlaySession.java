package com.gameflix.subscription;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One play session: a user started playing a game. Stored as a row of {@code play_session}.
 *
 * <p>Where it sits: {@link EntitlementService} creates it when access is granted, counts the
 * active ones for the session limit, lists them and ends them.
 *
 * <p>Satisfies docs/SPEC.md section 7 (table {@code play_session}; M-05, M-06) and rule E-6
 * ({@code last_seen_at} is set at the start and is the only column the active-session rule reads,
 * so a heartbeat endpoint can later just update it). {@code user_id} and {@code game_id} are plain
 * numbers with no foreign key: they belong to other services.
 */
@Entity
@Table(name = "play_session")
public class PlaySession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "game_id", nullable = false)
    private Long gameId;

    // A copy of the title at start time, so listing sessions needs no call to Catalog.
    @Column(name = "game_title", nullable = false, length = 120)
    private String gameTitle;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    // Null while the session is open; set when the user ends it.
    @Column(name = "ended_at")
    private Instant endedAt;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected PlaySession() {
    }

    /**
     * Starts a new session. {@code lastSeenAt} starts equal to {@code startedAt} (rule E-6).
     *
     * @param userId    the player's user id
     * @param gameId    the game's id in Catalog
     * @param gameTitle the game's title
     * @param startedAt the moment access was granted
     */
    public PlaySession(Long userId, Long gameId, String gameTitle, Instant startedAt) {
        this.userId = userId;
        this.gameId = gameId;
        this.gameTitle = gameTitle;
        this.startedAt = startedAt;
        this.lastSeenAt = startedAt;
    }

    /**
     * Ends the session.
     *
     * @param when the moment the user ended it
     */
    public void end(Instant when) {
        this.endedAt = when;
    }

    /** @return the database id */
    public Long getId() {
        return id;
    }

    /** @return the player's user id */
    public Long getUserId() {
        return userId;
    }

    /** @return the game's id */
    public Long getGameId() {
        return gameId;
    }

    /** @return the game's title */
    public String getGameTitle() {
        return gameTitle;
    }

    /** @return when the session started */
    public Instant getStartedAt() {
        return startedAt;
    }

    /** @return when the session was last seen alive (today: its start) */
    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    /** @return when the session was ended, or null while open */
    public Instant getEndedAt() {
        return endedAt;
    }
}
