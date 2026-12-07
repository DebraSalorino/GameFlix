package com.gameflix.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One entry of a game's tier schedule: "from this moment on, the game needs this tier".
 *
 * <p>Where it sits: a {@link Game} owns its entries; {@link GameService#currentTierRank} picks the
 * one in effect and {@link GameService#upcomingTierChange} the next one.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.1 (table {@code tier_schedule}; REQ-CAT-003, 022).
 */
// @Entity: maps to a table. @Table: tier_schedule (created by V3__tier_schedule.sql).
@Entity
@Table(name = "tier_schedule")
public class TierScheduleEntry {

    // @Id + @GeneratedValue(IDENTITY): primary key chosen by MySQL's AUTO_INCREMENT.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @ManyToOne: many entries belong to one game; @JoinColumn names the foreign key column.
    @ManyToOne
    @JoinColumn(name = "game_id", nullable = false, updatable = false)
    private Game game;

    // 1 Essential, 2 Premium, 3 Ultimate.
    @Column(name = "tier_rank", nullable = false)
    private int tierRank;

    // From this moment on the entry is in effect (until a later entry takes over).
    @Column(name = "effective_from", nullable = false)
    private Instant effectiveFrom;

    // When the entry was made; breaks ties between entries that start at the same moment.
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only: it builds the object from a row with this constructor, then fills the fields. */
    protected TierScheduleEntry() {
    }

    /**
     * @param game          the game
     * @param tierRank      1, 2 or 3
     * @param effectiveFrom when the entry takes effect
     * @param createdAt     when the entry was made
     */
    public TierScheduleEntry(Game game, int tierRank, Instant effectiveFrom, Instant createdAt) {
        this.game = game;
        this.tierRank = tierRank;
        this.effectiveFrom = effectiveFrom;
        this.createdAt = createdAt;
    }

    /**
     * Moves a future entry to another tier or moment (docs/SPEC-R2.md section 6.6).
     *
     * @param newTierRank      1 to 3
     * @param newEffectiveFrom the new moment
     */
    public void reschedule(int newTierRank, Instant newEffectiveFrom) {
        this.tierRank = newTierRank;
        this.effectiveFrom = newEffectiveFrom;
    }

    /** @return the entry's id */
    public Long getId() {
        return id;
    }

    /** @return the game */
    public Game getGame() {
        return game;
    }

    /** @return 1, 2 or 3 */
    public int getTierRank() {
        return tierRank;
    }

    /** @return when the entry takes effect */
    public Instant getEffectiveFrom() {
        return effectiveFrom;
    }

    /** @return when the entry was made */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
