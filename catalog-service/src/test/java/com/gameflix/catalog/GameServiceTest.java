package com.gameflix.catalog;

import com.gameflix.catalog.dto.AccessRulesResponse;
import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.GamePageResponse;
import com.gameflix.catalog.dto.GameSearchParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GameService}: the visibility, leaving-soon and not-found rules
 * (docs/SPEC.md section 6, "Tests"; M-09; Backend Test assignment A-05), access rules only for
 * PUBLISHED games (D-63), and the "available at tier" filter (D-64).
 *
 * <p>The repositories are Mockito mocks and the clock is fixed, so these tests need no MySQL,
 * no Spring and no network, and "now" never moves.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class GameServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // Search parameters with no filters at all: every visible game, first page, default size.
    private static final GameSearchParams NO_FILTERS = new GameSearchParams(null, null, null, null, null, null);

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    private GameService gameService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        gameService = new GameService(gameRepository, genreRepository, fixedClock);
    }

    /**
     * Rule 1: a PUBLISHED game inside its licensing window is visible.
     * Sends: getVisibleGame(1) where game 1 started a year ago and ends in a year.
     * Expects: the detail record with the game's title.
     */
    @Test
    void visibleGame_isReturned() {
        Game game = game("Visible Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findById(1L)).thenReturn(Optional.of(game));

        GameDetailResponse detail = gameService.getVisibleGame(1L);

        assertEquals("Visible Game", detail.title());
    }

    /**
     * Rule 1: a DRAFT game is hidden, even inside its licensing window.
     * Sends: a search with no filters over one DRAFT game and one visible game.
     * Expects: only the visible game in the results.
     */
    @Test
    void draftGame_isHidden() {
        Game draft = game("Draft Game", GameStatus.DRAFT, NOW.minus(days(365)), NOW.plus(days(365)));
        Game visible = game("Visible Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(draft, visible));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertEquals(1, page.totalElements());
        assertEquals("Visible Game", page.content().get(0).title());
    }

    /**
     * Rule 1: a game whose license has not started yet is hidden.
     * Sends: getVisibleGame(1) where game 1's license starts tomorrow.
     * Expects: GameNotFoundException (the public sees it as missing).
     */
    @Test
    void gameBeforeLicenseStart_isHidden() {
        Game game = game("Future Game", GameStatus.PUBLISHED, NOW.plus(days(1)), NOW.plus(days(365)));
        when(gameRepository.findById(1L)).thenReturn(Optional.of(game));

        assertThrows(GameNotFoundException.class, () -> gameService.getVisibleGame(1L));
    }

    /**
     * Rule 1: a game whose license ended is hidden; the end moment itself is excluded.
     * Sends: a search over one game whose license ended exactly at NOW.
     * Expects: no results.
     */
    @Test
    void gamePastLicenseEnd_isHidden() {
        Game game = game("Expired Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW);
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertEquals(0, page.totalElements());
    }

    /**
     * Rule 2: a visible game whose license ends in 13 days is "leaving soon".
     * Sends: a search over one game ending 13 days from NOW.
     * Expects: leavingSoon = true.
     */
    @Test
    void leavingSoon_trueAt13Days() {
        Game game = game("Leaving Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(13)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertTrue(page.content().get(0).leavingSoon());
    }

    /**
     * Rule 2: a visible game whose license ends in 15 days is not "leaving soon" yet.
     * Sends: a search over one game ending 15 days from NOW.
     * Expects: leavingSoon = false.
     */
    @Test
    void leavingSoon_falseAt15Days() {
        Game game = game("Staying Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(15)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertFalse(page.content().get(0).leavingSoon());
    }

    /**
     * EDGE CASE: an id that does not exist.
     * Sends: getAccessRules(999) with the repository returning nothing.
     * Expects: GameNotFoundException, which GlobalExceptionHandler turns into 404.
     */
    @Test
    void unknownId_throwsNotFound() {
        when(gameRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(GameNotFoundException.class, () -> gameService.getAccessRules(999L));
    }

    /**
     * EDGE CASE. Rule (D-63): a game that is not PUBLISHED has no access rules, so it can never be
     * played, even inside its licensing window.
     * Sends: getAccessRules(8) where game 8 is a DRAFT licensed from a year ago to a year ahead.
     * Expects: GameNotFoundException, which GlobalExceptionHandler turns into 404 "Game not found".
     */
    @Test
    void draftGame_hasNoAccessRules() {
        Game draft = game("Draft Game", GameStatus.DRAFT, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findById(8L)).thenReturn(Optional.of(draft));

        assertThrows(GameNotFoundException.class, () -> gameService.getAccessRules(8L));
    }

    /**
     * Rule (D-63): a PUBLISHED game outside its licensing window still returns its rules, so the
     * Subscription Service can answer LICENSE_EXPIRED.
     * Sends: getAccessRules(12) where game 12 is PUBLISHED but its license starts in 30 days.
     * Expects: the rules, with that licenseStart.
     */
    @Test
    void publishedGameOutsideLicenseWindow_stillHasAccessRules() {
        Instant start = NOW.plus(days(30));
        Game future = game("Future Game", GameStatus.PUBLISHED, start, NOW.plus(days(365)));
        when(gameRepository.findById(12L)).thenReturn(Optional.of(future));

        AccessRulesResponse rules = gameService.getAccessRules(12L);

        assertEquals("Future Game", rules.title());
        assertEquals(start, rules.licenseStart());
    }

    /**
     * Rule 3 (D-64): tier=2 means "available at tier 2": games of tier 1 and 2, not tier 3.
     * Sends: a search with tier=2 over three visible games of tiers 1, 2 and 3.
     * Expects: the tier 1 and tier 2 games only.
     */
    @Test
    void tierFilter_returnsGamesAvailableAtThatTier() {
        Instant start = NOW.minus(days(365));
        Instant end = NOW.plus(days(365));
        Game tierOne = game("Tier One Game", GameStatus.PUBLISHED, start, end, 1);
        Game tierTwo = game("Tier Two Game", GameStatus.PUBLISHED, start, end, 2);
        Game tierThree = game("Tier Three Game", GameStatus.PUBLISHED, start, end, 3);
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(tierOne, tierTwo, tierThree));
        GameSearchParams tierTwoFilter = new GameSearchParams(null, null, 2, null, null, null);

        GamePageResponse page = gameService.searchGames(tierTwoFilter);

        assertEquals(2, page.totalElements());
        assertEquals("Tier One Game", page.content().get(0).title());
        assertEquals("Tier Two Game", page.content().get(1).title());
    }

    // ------------------------------------------------------------------ helpers

    /** @return a Duration of the given number of days */
    private static Duration days(long count) {
        return Duration.ofDays(count);
    }

    /**
     * Builds a tier-1 game, permitted in US, EU and UK, with no genres.
     *
     * @return a game with the given title, status and licensing window
     */
    private static Game game(String title, GameStatus status, Instant licenseStart, Instant licenseEnd) {
        return game(title, status, licenseStart, licenseEnd, 1);
    }

    /**
     * Builds a game of the given tier, permitted in US, EU and UK, with no genres.
     *
     * @return a game with the given title, status, licensing window and tier
     */
    private static Game game(String title, GameStatus status, Instant licenseStart, Instant licenseEnd, int tierRank) {
        return new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.", "Long text.",
                "Publisher", "Developer", LocalDate.of(2026, 1, 1), "https://placehold.co/400x225",
                tierRank, status, licenseStart, licenseEnd, new HashSet<>(), new HashSet<>(Set.of("US", "EU", "UK")));
    }
}
