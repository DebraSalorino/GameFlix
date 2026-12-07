package com.gameflix.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests the catalog seed's tier schedule (run 11 review: the flow check alone cannot tell a broken
 * seed from a change that has already happened).
 */
// @ExtendWith(MockitoExtension): creates the @Mock fields before each test.
@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    /** The first start of the demo volume, in the middle of a day. */
    private static final Instant FIRST_START = Instant.parse("2026-12-07T18:47:24Z");

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    /**
     * Rule (SPEC-R2 section 10, D-91): every seeded game has a tier in effect, and Hollow Crown of
     * Vael is tier 3 now with a move to tier 2 at midnight UTC ten days after the first start.
     * Sends: run() on an empty catalog at 2026-12-07T18:47:24Z.
     * Expects: every saved game has a current tier; Hollow Crown is tier 3 with an upcoming change
     * (2, 2026-12-17T00:00:00Z); Starfall Cartographers is tier 3 with no upcoming change.
     */
    @Test
    @SuppressWarnings("unchecked")
    void seed_givesEveryGameATier_andHollowCrownAFutureMove() {
        when(gameRepository.count()).thenReturn(0L);
        when(genreRepository.save(any(Genre.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);
        new DataSeeder(gameRepository, genreRepository, clock).run(null);

        ArgumentCaptor<List<Game>> saved = ArgumentCaptor.forClass(List.class);
        verify(gameRepository).saveAll(saved.capture());
        GameService rules = new GameService(gameRepository, genreRepository, clock);

        for (Game game : saved.getValue()) {
            assertNotNull(rules.currentTierRank(game, FIRST_START), game.getTitle() + " has no tier");
            if (game.getTitle().equals("Hollow Crown of Vael")) {
                assertEquals(Integer.valueOf(3), rules.currentTierRank(game, FIRST_START));
                assertEquals(2, rules.upcomingTierChange(game, FIRST_START).tierRank());
                assertEquals(Instant.parse("2026-12-17T00:00:00Z"),
                        rules.upcomingTierChange(game, FIRST_START).effectiveFrom());
            }
            if (game.getTitle().equals("Starfall Cartographers")) {
                assertEquals(Integer.valueOf(3), rules.currentTierRank(game, FIRST_START));
                assertNull(rules.upcomingTierChange(game, FIRST_START));
            }
        }
    }
}
