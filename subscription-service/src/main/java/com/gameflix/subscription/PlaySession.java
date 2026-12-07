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
 * ({@code last_seen_at} is the only column the active-session rule reads, and the only one a
 * heartbeat changes). Release 2 adds the profile, the device and why the session ended
 * (docs/SPEC-R2.md section 7.6). {@code user_id}, {@code profile_id} and {@code game_id} are plain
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

    // Null while the session is open; set when it ends.
    @Column(name = "ended_at")
    private Instant endedAt;

    // The profile playing (from the token's profileId; run 18). Null for older sessions.
    @Column(name = "profile_id")
    private Long profileId;

    // A short description such as "Chrome on macOS", shown on the account page.
    @Column(name = "device", length = 200)
    private String device;

    // Why it ended: USER_ENDED, STALE, ADMIN, or a reason code of the access decision.
    @Column(name = "end_reason", length = 30)
    private String endReason;

    /** Empty constructor that JPA needs to build the object when it loads a row. */
    protected PlaySession() {
    }

    /**
     * Starts a new session. {@code lastSeenAt} starts equal to {@code startedAt} (rule E-6).
     *
     * @param userId    the player's user id
     * @param profileId the profile playing
     * @param gameId    the game's id in Catalog
     * @param gameTitle the game's title
     * @param device    a short device description, or null
     * @param startedAt the moment access was granted
     */
    public PlaySession(Long userId, Long profileId, Long gameId, String gameTitle, String device, Instant startedAt) {
        this.userId = userId;
        this.profileId = profileId;
        this.gameId = gameId;
        this.gameTitle = gameTitle;
        this.device = device;
        this.startedAt = startedAt;
        this.lastSeenAt = startedAt;
    }

    /**
     * Ends the session, keeping the first end if it had already ended.
     *
     * @param when   the moment it ended
     * @param reason USER_ENDED, STALE, ADMIN, or a reason code
     */
    public void end(Instant when, String reason) {
        if (this.endedAt == null) {
            this.endedAt = when;
            this.endReason = reason;
        }
    }

    /**
     * A heartbeat: the only change a heartbeat makes is {@code lastSeenAt} (rule E-6).
     *
     * @param when the moment of the heartbeat
     */
    public void seen(Instant when) {
        this.lastSeenAt = when;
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

    /** @return the profile playing, or null for older sessions */
    public Long getProfileId() {
        return profileId;
    }

    /** @return the device description, or null */
    public String getDevice() {
        return device;
    }

    /** @return why it ended, or null while open */
    public String getEndReason() {
        return endReason;
    }
}
