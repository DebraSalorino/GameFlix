package com.gameflix.catalog;

/**
 * The publishing state of a game.
 *
 * <p>Where it sits: stored on every {@link Game} row (column {@code status}). Only PUBLISHED games
 * can be visible ({@link GameService#isVisible}).
 *
 * <p>Satisfies docs/SPEC.md section 6 (status DRAFT, PUBLISHED, ARCHIVED) and section 11, rule E-4
 * (stored as text, so a new status needs no schema change).
 */
public enum GameStatus {
    DRAFT,
    PUBLISHED,
    ARCHIVED
}
