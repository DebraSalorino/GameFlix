package com.gameflix.catalog;

import com.gameflix.catalog.dto.AccessRulesResponse;
import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.GamePageResponse;
import com.gameflix.catalog.dto.GameRowsResponse;
import com.gameflix.catalog.dto.GameSearchParams;
import com.gameflix.catalog.dto.GameSummaryResponse;
import com.gameflix.catalog.dto.UpcomingTierChange;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GameService}: the visibility, leaving-soon and not-found rules
 * (docs/SPEC.md section 6, "Tests"; M-09; Backend Test assignment A-05), access rules only for
 * PUBLISHED games (D-63), the "available at tier" filter (D-64), and the tier schedule
 * (run 11-tier-schedule, spec.md AC-1 to AC-3; docs/SPEC-R2.md section 6.1), relevance search
 * (run 12-search, spec.md AC-1 to AC-5; docs/SPEC-R2.md section 6.4), and the home page rows with
 * the summary's slug and leavingOn (run 31-catalog-data, spec.md AC-4), and the detail's leavingOn
 * (run 35-game-page, spec.md AC-6).
 *
 * <p>The repositories are Mockito mocks and the clock is fixed, so these tests need no MySQL,
 * no Spring and no network, and "now" never moves.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class GameServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The effectiveFrom of the one schedule entry every fixture game gets (as the V3 migration and
    // DataSeeder give every game), so each game has its tier in effect at NOW.
    private static final Instant SCHEDULE_START = Instant.parse("2000-01-01T00:00:00Z");

    // The moment of the example tier change in idea.md: tier 3 becomes tier 2.
    private static final Instant CHANGE_AT = Instant.parse("2026-12-17T00:00:00Z");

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

    // ------------------------------------------------------------------ tier schedule (run 11)

    /**
     * Run 11 review. Rule: two entries that start at the same moment give the same answer every
     * time: the one made later wins.
     * Sends: entries (3, 2000-01-01, made 2000-01-01) and (2, 2000-01-01, made 2026-01-01), asked at NOW.
     * Expects: currentTierRank 2.
     */
    @Test
    void currentTierRank_sameMoment_newerEntryWins() {
        Game game = scheduledGame("Tied Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, SCHEDULE_START, Instant.parse("2026-01-01T00:00:00Z"));

        assertEquals(Integer.valueOf(2), gameService.currentTierRank(game, NOW));
    }

    /**
     * Rule AC-1: with one schedule entry, the current tier is that entry's tier.
     * Sends: currentTierRank at NOW for a game with the single entry (tier 3, 2000-01-01).
     * Expects: 3.
     */
    @Test
    void currentTier_oneEntry_isThatTier() {
        Game game = scheduledGame("One Entry Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);

        assertEquals(Integer.valueOf(3), gameService.currentTierRank(game, NOW));
    }

    /**
     * Rule AC-1 (idea.md example): a future entry is not in effect yet, so the older tier applies.
     * Sends: currentTierRank at 2026-12-16T00:00:00Z for entries (tier 3, 2000-01-01) and
     * (tier 2, 2026-12-17T00:00:00Z).
     * Expects: 3.
     */
    @Test
    void currentTier_beforeFutureEntry_isOlderTier() {
        Game game = scheduledGame("Moving Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);

        assertEquals(Integer.valueOf(3), gameService.currentTierRank(game, Instant.parse("2026-12-16T00:00:00Z")));
    }

    /**
     * EDGE CASE. Rule AC-1: an entry is in effect from exactly its effectiveFrom ("not after now").
     * Sends: currentTierRank at exactly 2026-12-17T00:00:00Z for entries (tier 3, 2000-01-01) and
     * (tier 2, 2026-12-17T00:00:00Z).
     * Expects: 2.
     */
    @Test
    void currentTier_atExactlyEffectiveFrom_isNewTier() {
        Game game = scheduledGame("Moving Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);

        assertEquals(Integer.valueOf(2), gameService.currentTierRank(game, CHANGE_AT));
    }

    /**
     * EDGE CASE. Rule AC-1: a game whose only entry is in the future has no tier in effect.
     * Sends: currentTierRank at NOW for a game with only the entry (tier 2, 2026-12-17).
     * Expects: null.
     */
    @Test
    void currentTier_noEffectiveEntry_isNull() {
        Game game = scheduledGame("Not Yet Tiered Game");
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);

        assertNull(gameService.currentTierRank(game, NOW));
    }

    /**
     * EDGE CASE. Rule AC-1: a game with no tier in effect is hidden from search.
     * Sends: a search with no filters over a game whose only entry starts 2026-12-17 and a visible
     * tier-1 game.
     * Expects: only the visible game.
     */
    @Test
    void noEffectiveEntry_isHiddenFromSearch() {
        Game untiered = scheduledGame("Not Yet Tiered Game");
        untiered.addTierEntry(2, CHANGE_AT, SCHEDULE_START);
        Game visible = game("Visible Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(untiered, visible));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertEquals(1, page.totalElements());
        assertEquals("Visible Game", page.content().get(0).title());
    }

    /**
     * EDGE CASE. Rule AC-1: a game with no tier in effect has no detail page (404).
     * Sends: getVisibleGame(20) where game 20's only entry starts 2026-12-17.
     * Expects: GameNotFoundException.
     */
    @Test
    void noEffectiveEntry_detailIsNotFound() {
        Game untiered = scheduledGame("Not Yet Tiered Game");
        untiered.addTierEntry(2, CHANGE_AT, SCHEDULE_START);
        when(gameRepository.findById(20L)).thenReturn(Optional.of(untiered));

        assertThrows(GameNotFoundException.class, () -> gameService.getVisibleGame(20L));
    }

    /**
     * EDGE CASE. Rule AC-1: a game with no tier in effect has no access rules (404), so it cannot
     * be played.
     * Sends: getAccessRules(20) where game 20 is PUBLISHED but its only entry starts 2026-12-17.
     * Expects: GameNotFoundException.
     */
    @Test
    void noEffectiveEntry_accessRulesAreNotFound() {
        Game untiered = scheduledGame("Not Yet Tiered Game");
        untiered.addTierEntry(2, CHANGE_AT, SCHEDULE_START);
        when(gameRepository.findById(20L)).thenReturn(Optional.of(untiered));

        assertThrows(GameNotFoundException.class, () -> gameService.getAccessRules(20L));
    }

    /**
     * Rule AC-2: with no future entry there is no upcoming tier change.
     * Sends: upcomingTierChange at NOW for a game with only the entry (tier 3, 2000-01-01).
     * Expects: null.
     */
    @Test
    void upcomingChange_noFutureEntry_isNull() {
        Game game = scheduledGame("Settled Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);

        assertNull(gameService.upcomingTierChange(game, NOW));
    }

    /**
     * Rule AC-2: a future entry is the upcoming tier change.
     * Sends: upcomingTierChange at NOW (2026-12-08) for entries (tier 3, 2000-01-01) and
     * (tier 2, 2026-12-17T00:00:00Z).
     * Expects: UpcomingTierChange(2, 2026-12-17T00:00:00Z).
     */
    @Test
    void upcomingChange_oneFutureEntry_isThatEntry() {
        Game game = scheduledGame("Moving Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);

        assertEquals(new UpcomingTierChange(2, CHANGE_AT), gameService.upcomingTierChange(game, NOW));
    }

    /**
     * Rule AC-2: with two future entries, the upcoming change is the earliest one.
     * Sends: upcomingTierChange at NOW for entries (tier 3, 2000-01-01), (tier 1, 2027-06-01) and
     * (tier 2, 2026-12-17T00:00:00Z), the later one added first.
     * Expects: UpcomingTierChange(2, 2026-12-17T00:00:00Z).
     */
    @Test
    void upcomingChange_twoFutureEntries_isEarliest() {
        Game game = scheduledGame("Moving Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(1, Instant.parse("2027-06-01T00:00:00Z"), SCHEDULE_START);
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);

        assertEquals(new UpcomingTierChange(2, CHANGE_AT), gameService.upcomingTierChange(game, NOW));
    }

    /**
     * Rule AC-2: the detail response carries the upcoming tier change, and the current tier.
     * Sends: getVisibleGame(21) at NOW (2026-12-08) for entries (tier 3, 2000-01-01) and
     * (tier 2, 2026-12-17T00:00:00Z).
     * Expects: tierRequired 3 and upcomingTierChange (2, 2026-12-17T00:00:00Z).
     */
    @Test
    void detail_carriesUpcomingTierChange() {
        Game game = scheduledGame("Moving Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, CHANGE_AT, SCHEDULE_START);
        when(gameRepository.findById(21L)).thenReturn(Optional.of(game));

        GameDetailResponse detail = gameService.getVisibleGame(21L);

        assertEquals(3, detail.tierRequired());
        assertEquals(new UpcomingTierChange(2, CHANGE_AT), detail.upcomingTierChange());
    }

    /**
     * Rule AC-2: a detail response without a future entry has a null upcomingTierChange.
     * Sends: getVisibleGame(1) for a visible tier-1 game with one entry since 2000-01-01.
     * Expects: upcomingTierChange null.
     */
    @Test
    void detail_withoutFutureEntry_hasNullUpcomingTierChange() {
        Game game = game("Visible Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findById(1L)).thenReturn(Optional.of(game));

        GameDetailResponse detail = gameService.getVisibleGame(1L);

        assertNull(detail.upcomingTierChange());
    }

    /**
     * Rule AC-3 (E-2): access-rules report the current tier, not the first or the upcoming one.
     * Sends: getAccessRules(22) at NOW (2026-12-08) for entries (tier 3, 2000-01-01),
     * (tier 2, 2026-12-01) and (tier 1, 2026-12-17).
     * Expects: tierRank 2.
     */
    @Test
    void accessRules_followCurrentTier() {
        Game game = scheduledGame("Moved Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, Instant.parse("2026-12-01T00:00:00Z"), SCHEDULE_START);
        game.addTierEntry(1, CHANGE_AT, SCHEDULE_START);
        when(gameRepository.findById(22L)).thenReturn(Optional.of(game));

        AccessRulesResponse rules = gameService.getAccessRules(22L);

        assertEquals(2, rules.tierRank());
    }

    /**
     * Rule AC-3 (D-64, E-2): the tier filter and the summary use the current tier.
     * Sends: a search with tier=2 over a game that was tier 3 and became tier 2 on 2026-12-01.
     * Expects: the game is listed, with tierRequired 2.
     */
    @Test
    void tierFilter_usesCurrentTier() {
        Game game = scheduledGame("Moved Game");
        game.addTierEntry(3, SCHEDULE_START, SCHEDULE_START);
        game.addTierEntry(2, Instant.parse("2026-12-01T00:00:00Z"), SCHEDULE_START);
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));
        GameSearchParams tierTwoFilter = new GameSearchParams(null, null, 2, null, null, null);

        GamePageResponse page = gameService.searchGames(tierTwoFilter);

        assertEquals(1, page.totalElements());
        assertEquals(2, page.content().get(0).tierRequired());
    }

    // ------------------------------------------------------------------ search (run 12)

    // The seeded title every scoring example in idea.md uses.
    private static final String EMBER = "Ember Wastes Run";

    /**
     * Rule AC-1 (score 4): the title starts with the whole query.
     * Sends: searchScore("Ember Wastes Run", "ember").
     * Expects: 4.
     */
    @Test
    void searchScore_titleStartsWithQuery_is4() {
        assertEquals(4, gameService.searchScore(EMBER, "ember"));
    }

    /**
     * Rule AC-1 (score 3): the title contains the whole query, not at the start.
     * Sends: searchScore("Ember Wastes Run", "wastes").
     * Expects: 3.
     */
    @Test
    void searchScore_titleContainsQuery_is3() {
        assertEquals(3, gameService.searchScore(EMBER, "wastes"));
    }

    /**
     * Rule AC-1 (score 2): every query word starts some title word (prefix matching).
     * Sends: searchScore("Ember Wastes Run", "was ru").
     * Expects: 2.
     */
    @Test
    void searchScore_everyWordIsAPrefix_is2() {
        assertEquals(2, gameService.searchScore(EMBER, "was ru"));
    }

    /**
     * Rule AC-1 (score 1): a 4-letter query word may be 1 edit away from a title word.
     * Sends: searchScore("Ember Wastes Run", "embr").
     * Expects: 1 ("embr" is one deletion from "ember").
     */
    @Test
    void searchScore_typoWithinAllowedDistance_is1() {
        assertEquals(1, gameService.searchScore(EMBER, "embr"));
    }

    /**
     * EDGE CASE. Rule AC-1 (score 0): an 8-letter word allows distance 2, but "wastelnd" is 3
     * away from "wastes".
     * Sends: searchScore("Ember Wastes Run", "wastelnd").
     * Expects: 0.
     */
    @Test
    void searchScore_typoBeyondAllowedDistance_is0() {
        assertEquals(0, gameService.searchScore(EMBER, "wastelnd"));
    }

    /**
     * Rule AC-1 (score 0): a query that matches nothing.
     * Sends: searchScore("Ember Wastes Run", "xyz").
     * Expects: 0.
     */
    @Test
    void searchScore_noMatch_is0() {
        assertEquals(0, gameService.searchScore(EMBER, "xyz"));
    }

    /**
     * Rule AC-1: score-0 games are dropped, so a query that matches nothing gives an empty page
     * (the page then shows the no-results state).
     * Sends: a search with q=xyz over the visible game "Ember Wastes Run".
     * Expects: totalElements 0 and no content.
     */
    @Test
    void searchGames_noMatch_returnsEmptyPage() {
        Game game = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("xyz", null, null, null, null, null));

        assertEquals(0, page.totalElements());
        assertTrue(page.content().isEmpty());
    }

    /**
     * Rule AC-2: results are ordered by score first, so a score-4 game comes before a score-1
     * game even when the score-1 game is newer.
     * Sends: a search with q=ember over "Amber Coast" (released 2026-06-01, score 1) and
     * "Ember Wastes Run" (released 2025-03-01, score 4), newest first as the repository returns them.
     * Expects: [Ember Wastes Run, Amber Coast].
     */
    @Test
    void searchGames_higherScoreBeforeNewerRelease() {
        Game newerTypoMatch = gameReleased("Amber Coast", 1, LocalDate.of(2026, 6, 1));
        Game olderStartMatch = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newerTypoMatch, olderStartMatch));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("ember", null, null, null, null, null));

        assertEquals(2, page.totalElements());
        assertEquals(EMBER, page.content().get(0).title());
        assertEquals("Amber Coast", page.content().get(1).title());
    }

    /**
     * Run 12 review. Rule: words of 1 to 3 letters allow no typo.
     * Sends: searchScore("Ember Wastes Run", "sun") ("sun" is 1 edit from "run").
     * Expects: 0.
     */
    @Test
    void searchScore_threeLetterWord_allowsNoTypo() {
        assertEquals(0, gameService.searchScore(EMBER, "sun"));
    }

    /**
     * Run 12 review. Rule: words of 4 to 7 letters allow one typo, not two.
     * Sends: searchScore("Starfall Drift", "drifd") (1 edit) and "drfd" (2 edits from "drift").
     * Expects: 1 and 0.
     */
    @Test
    void searchScore_fourToSevenLetters_allowOneTypo() {
        assertEquals(1, gameService.searchScore("Starfall Drift", "drifd"));
        assertEquals(0, gameService.searchScore("Starfall Drift", "drfd"));
    }

    /**
     * Run 12 review. Rule: words of 8 or more letters allow two typos, not three.
     * Sends: searchScore("Starfall Cartographers", "cartograhpers") (2 edits) and "cartigrahpers" (3).
     * Expects: 1 and 0.
     */
    @Test
    void searchScore_eightOrMoreLetters_allowTwoTypos() {
        assertEquals(1, gameService.searchScore("Starfall Cartographers", "cartograhpers"));
        assertEquals(0, gameService.searchScore("Starfall Cartographers", "cartigrahpers"));
    }

    /**
     * Run 12 review (assumption 3). Rule: a query with no letters or digits matches nothing.
     * Sends: searchScore("Ember Wastes Run", "!!!").
     * Expects: 0.
     */
    @Test
    void searchScore_punctuationOnly_isZero() {
        assertEquals(0, gameService.searchScore(EMBER, "!!!"));
    }

    /**
     * Run 12 review (assumption 2). Rule: games with the same score keep newest release first.
     * Sends: q "ember" over "Ember Tower" (2026-06-01) and "Ember Wastes Run" (2025-03-01), both 4.
     * Expects: Ember Tower, then Ember Wastes Run.
     */
    @Test
    void searchGames_sameScore_newestReleaseFirst() {
        Game newer = gameReleased("Ember Tower", 1, LocalDate.of(2026, 6, 1));
        Game older = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newer, older));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("ember", null, null, null, null, null));

        assertEquals("Ember Tower", page.content().get(0).title());
        assertEquals(EMBER, page.content().get(1).title());
    }

    /**
     * Rule AC-3 (REQ-CAT-017): with no q, every visible game is listed, newest release first.
     * Sends: a search with no filters over games released 2026-06-01, 2025-09-01 and 2025-03-01.
     * Expects: the same three games, newest release first.
     */
    @Test
    void searchGames_noQuery_newestReleaseFirst() {
        Game newest = gameReleased("Amber Coast", 1, LocalDate.of(2026, 6, 1));
        Game middle = gameReleased("Starfall Drift", 1, LocalDate.of(2025, 9, 1));
        Game oldest = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newest, middle, oldest));

        GamePageResponse page = gameService.searchGames(NO_FILTERS);

        assertEquals(3, page.totalElements());
        assertEquals("Amber Coast", page.content().get(0).title());
        assertEquals("Starfall Drift", page.content().get(1).title());
        assertEquals(EMBER, page.content().get(2).title());
    }

    /**
     * EDGE CASE. Rule AC-3: a q of only spaces counts as blank, so nothing is scored or dropped.
     * Sends: a search with q="   " over games released 2026-06-01 and 2025-03-01.
     * Expects: both games, newest release first.
     */
    @Test
    void searchGames_spacesOnlyQuery_isBlank_newestReleaseFirst() {
        Game newer = gameReleased("Amber Coast", 1, LocalDate.of(2026, 6, 1));
        Game older = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newer, older));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("   ", null, null, null, null, null));

        assertEquals(2, page.totalElements());
        assertEquals("Amber Coast", page.content().get(0).title());
        assertEquals(EMBER, page.content().get(1).title());
    }

    /**
     * Rule AC-4: Levenshtein distance, one deletion.
     * Sends: editDistance("ember", "embr").
     * Expects: 1.
     */
    @Test
    void editDistance_oneDeletion_is1() {
        assertEquals(1, GameService.editDistance("ember", "embr"));
    }

    /**
     * Rule AC-4: the textbook Levenshtein example (two substitutions and one insertion).
     * Sends: editDistance("kitten", "sitting").
     * Expects: 3.
     */
    @Test
    void editDistance_kittenSitting_is3() {
        assertEquals(3, GameService.editDistance("kitten", "sitting"));
    }

    /**
     * EDGE CASE. Rule AC-4: from the empty string, every letter is one insertion.
     * Sends: editDistance("", "abc").
     * Expects: 3.
     */
    @Test
    void editDistance_emptyToAbc_is3() {
        assertEquals(3, GameService.editDistance("", "abc"));
    }

    /**
     * Rule AC-5: filters apply before scoring, so a matching game outside the tier filter is
     * still left out.
     * Sends: a search with q=ember and tier=1 over "Ember Wastes Run" (tier 1) and "Ember Tower"
     * (tier 3, also score 4).
     * Expects: only "Ember Wastes Run", totalElements 1.
     */
    @Test
    void searchGames_filtersApplyBeforeScoring() {
        Game tierOne = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        Game tierThree = gameReleased("Ember Tower", 3, LocalDate.of(2026, 6, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(tierThree, tierOne));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("ember", null, 1, null, null, null));

        assertEquals(1, page.totalElements());
        assertEquals(EMBER, page.content().get(0).title());
    }

    /**
     * Rule AC-5: paging applies after ordering by score, and totalElements counts every match.
     * Sends: searches with q=ember, size 1, pages 0 and 1, over "Amber Coast" (newest, score 1),
     * "Old Ember Mine" (score 3) and "Ember Wastes Run" (oldest, score 4).
     * Expects: page 0 holds "Ember Wastes Run", page 1 holds "Old Ember Mine"; totalElements 3,
     * totalPages 3.
     */
    @Test
    void searchGames_pagingAppliesAfterOrdering() {
        Game newestTypo = gameReleased("Amber Coast", 1, LocalDate.of(2026, 6, 1));
        Game middleContains = gameReleased("Old Ember Mine", 1, LocalDate.of(2025, 9, 1));
        Game oldestStart = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc())
                .thenReturn(List.of(newestTypo, middleContains, oldestStart));

        GamePageResponse first = gameService.searchGames(new GameSearchParams("ember", null, null, null, 0, 1));
        GamePageResponse second = gameService.searchGames(new GameSearchParams("ember", null, null, null, 1, 1));

        assertEquals(3, first.totalElements());
        assertEquals(3, first.totalPages());
        assertEquals(1, first.content().size());
        assertEquals(EMBER, first.content().get(0).title());
        assertEquals("Old Ember Mine", second.content().get(0).title());
    }

    // ------------------------------------------------------------------ search per word (run 29)

    /**
     * Run 29 AC-1 (D-113). Rule: each query word matches on its own, and the score is the lowest
     * level any word needed: "embr" needs a typo (1), "was" is a word start (2).
     * Sends: searchScore("Ember Wastes Run", "embr was").
     * Expects: 1.
     */
    @Test
    void searchScore_typoWordAndPrefixWord_is1() {
        assertEquals(1, gameService.searchScore(EMBER, "embr was"));
    }

    /**
     * Run 29 AC-2 (D-113). Rule: the word order does not matter; the lowest word level still wins.
     * Sends: searchScore("Ember Wastes Run", "was embr").
     * Expects: 1.
     */
    @Test
    void searchScore_prefixWordThenTypoWord_is1() {
        assertEquals(1, gameService.searchScore(EMBER, "was embr"));
    }

    /**
     * Run 29 AC-2 (D-113). Rule: if any query word matches no title word, the game does not match.
     * Sends: searchScore("Ember Wastes Run", "embr xyz") ("xyz" matches nothing).
     * Expects: 0.
     */
    @Test
    void searchScore_oneWordMatchesNothing_is0() {
        assertEquals(0, gameService.searchScore(EMBER, "embr xyz"));
    }

    /**
     * EDGE CASE. Run 29 AC-2 (D-113). Rule: a 3-letter word still allows no typo when it is
     * matched on its own, so "sun" (1 edit from "run") fails and the whole query scores 0.
     * Sends: searchScore("Ember Wastes Run", "sun was").
     * Expects: 0.
     */
    @Test
    void searchScore_threeLetterTypoWordWithPrefixWord_is0() {
        assertEquals(0, gameService.searchScore(EMBER, "sun was"));
    }

    /**
     * Run 29 AC-1 (D-113). Rule: a mixed query (one typo word, one word start) now finds the game
     * through the normal search path.
     * Sends: a search with q="embr was" over the visible game "Ember Wastes Run".
     * Expects: totalElements 1, and the one result is "Ember Wastes Run".
     */
    @Test
    void searchGames_typoWordAndPrefixWord_findsEmberWastesRun() {
        Game game = gameReleased(EMBER, 1, LocalDate.of(2025, 3, 1));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GamePageResponse page = gameService.searchGames(new GameSearchParams("embr was", null, null, null, null, null));

        assertEquals(1, page.totalElements());
        assertEquals(EMBER, page.content().get(0).title());
    }

    // ------------------------------------------------------------------ home page rows (run 31)

    /**
     * Run 31 AC-4. Rule: "newest" holds at most 12 visible games, newest release first.
     * Sends: rows(empty popular) over 14 visible games released on 1 to 14 January 2026 (the
     * repository gives them newest first, as it does in production).
     * Expects: 12 games, "Release 14" first down to "Release 3".
     */
    @Test
    void rows_newest_isTwelveNewestFirst() {
        List<Game> games = new ArrayList<>();
        for (int day = 14; day >= 1; day--) {
            games.add(rowGame("Release " + day, GameStatus.PUBLISHED, LocalDate.of(2026, 1, day),
                    NOW.minus(days(365)), NOW.plus(days(365))));
        }
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(games);

        GameRowsResponse rows = gameService.rows(List.of());

        assertEquals(12, rows.newest().size());
        for (int i = 0; i < 12; i++) {
            assertEquals("Release " + (14 - i), rows.newest().get(i).title());
        }
    }

    /**
     * Run 31 AC-4. Rule: "leavingSoon" holds at most 12 visible leaving-soon games, the soonest
     * licence end first, whatever their release dates.
     * Sends: rows(empty popular) over 13 visible games ending 1 to 13 days from NOW, listed by the
     * repository in the opposite order (the one ending last has the newest release), plus one
     * visible game ending in a year.
     * Expects: 12 games, "Ends in 1" first down to "Ends in 12"; the game ending in a year is not there.
     */
    @Test
    void rows_leavingSoon_isTwelveSoonestEndFirst() {
        List<Game> games = new ArrayList<>();
        games.add(rowGame("Staying", GameStatus.PUBLISHED, LocalDate.of(2026, 6, 1),
                NOW.minus(days(365)), NOW.plus(days(365))));
        for (int daysLeft = 13; daysLeft >= 1; daysLeft--) {
            games.add(rowGame("Ends in " + daysLeft, GameStatus.PUBLISHED, LocalDate.of(2026, 1, daysLeft + 1),
                    NOW.minus(days(365)), NOW.plus(days(daysLeft))));
        }
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(games);

        GameRowsResponse rows = gameService.rows(List.of());

        assertEquals(12, rows.leavingSoon().size());
        for (int i = 0; i < 12; i++) {
            assertEquals("Ends in " + (i + 1), rows.leavingSoon().get(i).title());
            assertTrue(rows.leavingSoon().get(i).leavingSoon());
        }
    }

    /**
     * Run 31 AC-4. Rule: "featured" is the visible leaving-soon game with the nearest end date.
     * Sends: rows(empty popular) over a newest game that stays, a game ending in 9 days and a game
     * ending in 4 days.
     * Expects: featured is "Ends in 4".
     */
    @Test
    void rows_featured_isSoonestLeaving() {
        Game newest = rowGame("Newest", GameStatus.PUBLISHED, LocalDate.of(2026, 11, 1),
                NOW.minus(days(365)), NOW.plus(days(365)));
        Game later = rowGame("Ends in 9", GameStatus.PUBLISHED, LocalDate.of(2026, 6, 1),
                NOW.minus(days(365)), NOW.plus(days(9)));
        Game sooner = rowGame("Ends in 4", GameStatus.PUBLISHED, LocalDate.of(2026, 2, 1),
                NOW.minus(days(365)), NOW.plus(days(4)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newest, later, sooner));

        GameRowsResponse rows = gameService.rows(List.of());

        assertNotNull(rows.featured());
        assertEquals("Ends in 4", rows.featured().title());
    }

    /**
     * Run 31 AC-4. Rule: with no game leaving soon, "featured" is the newest visible game.
     * Sends: rows(empty popular) over two visible games ending in a year, released in November
     * and March 2026.
     * Expects: featured is the November game; leavingSoon is empty.
     */
    @Test
    void rows_noneLeaving_featuredIsNewest() {
        Game november = rowGame("November Game", GameStatus.PUBLISHED, LocalDate.of(2026, 11, 1),
                NOW.minus(days(365)), NOW.plus(days(365)));
        Game march = rowGame("March Game", GameStatus.PUBLISHED, LocalDate.of(2026, 3, 1),
                NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(november, march));

        GameRowsResponse rows = gameService.rows(List.of());

        assertTrue(rows.leavingSoon().isEmpty());
        assertNotNull(rows.featured());
        assertEquals("November Game", rows.featured().title());
    }

    /**
     * Run 31 AC-4 (EDGE CASE). Rule: with no visible game at all there is nothing to feature.
     * Sends: rows(empty popular) over an empty catalog.
     * Expects: featured null; newest and leavingSoon empty.
     */
    @Test
    void rows_emptyCatalog_featuredIsNull() {
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of());

        GameRowsResponse rows = gameService.rows(List.of());

        assertNull(rows.featured());
        assertTrue(rows.newest().isEmpty());
        assertTrue(rows.leavingSoon().isEmpty());
    }

    /**
     * Run 31 AC-4. Rule: "popular" is exactly the list the controller passes in (PlayHistoryService
     * already applies the popular rule).
     * Sends: rows(popular) with two summaries, over one visible game.
     * Expects: rows.popular() equals the list given, in the same order.
     */
    @Test
    void rows_popular_isTheListGiven() {
        Game game = rowGame("Only Game", GameStatus.PUBLISHED, LocalDate.of(2026, 1, 1),
                NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));
        List<GameSummaryResponse> popular = List.of(
                new GameSummaryResponse(3L, "Charlie", "Short.", "/covers/charlie.jpg", List.of("Action"), 1, false,
                        "charlie", null),
                new GameSummaryResponse(2L, "Bravo", "Short.", "/covers/bravo.jpg", List.of("Puzzle"), 2, false,
                        "bravo", null));

        GameRowsResponse rows = gameService.rows(popular);

        assertEquals(popular, rows.popular());
    }

    /**
     * Run 31 AC-4. Rule 1 (visibility) holds on the home page: a DRAFT, an ARCHIVED, a
     * not-yet-licensed and an expired game never appear in newest, leavingSoon or featured, even
     * when they are newer or end sooner than every visible game.
     * Sends: rows(empty popular) over those four hidden games (each released after, and ending
     * before, the visible one) and one visible game ending in 10 days.
     * Expects: newest and leavingSoon are just the visible game; featured is the visible game.
     */
    @Test
    void rows_neverIncludeHiddenGames() {
        Game draft = rowGame("Draft", GameStatus.DRAFT, LocalDate.of(2026, 12, 1),
                NOW.minus(days(365)), NOW.plus(days(2)));
        Game archived = rowGame("Archived", GameStatus.ARCHIVED, LocalDate.of(2026, 11, 30),
                NOW.minus(days(365)), NOW.plus(days(3)));
        Game notYetLicensed = rowGame("Not Yet Licensed", GameStatus.PUBLISHED, LocalDate.of(2026, 11, 29),
                NOW.plus(days(1)), NOW.plus(days(5)));
        Game expired = rowGame("Expired", GameStatus.PUBLISHED, LocalDate.of(2026, 11, 28),
                NOW.minus(days(365)), NOW.minus(days(1)));
        Game visible = rowGame("Visible", GameStatus.PUBLISHED, LocalDate.of(2026, 1, 1),
                NOW.minus(days(365)), NOW.plus(days(10)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc())
                .thenReturn(List.of(draft, archived, notYetLicensed, expired, visible));

        GameRowsResponse rows = gameService.rows(List.of());

        assertEquals(List.of("Visible"), titles(rows.newest()));
        assertEquals(List.of("Visible"), titles(rows.leavingSoon()));
        assertNotNull(rows.featured());
        assertEquals("Visible", rows.featured().title());
    }

    /**
     * Run 31 AC-4 (spec.md "Summaries"). Rule: a summary carries the game's slug, and leavingOn is
     * the UTC date of the licence end when the game is leaving soon.
     * Sends: a search over one visible game with slug "ember-wastes-run" whose licence ends at
     * 2026-12-12T01:00:00Z (3 days 13 hours after NOW; still the 11th in US time zones).
     * Expects: slug "ember-wastes-run"; leavingSoon true; leavingOn 2026-12-12.
     */
    @Test
    void summary_leavingGame_carriesSlugAndLeavingOn() {
        Game game = rowGame(EMBER, GameStatus.PUBLISHED, LocalDate.of(2026, 3, 27),
                NOW.minus(days(365)), Instant.parse("2026-12-12T01:00:00Z"));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GameSummaryResponse summary = gameService.searchGames(NO_FILTERS).content().get(0);

        assertEquals("ember-wastes-run", summary.slug());
        assertTrue(summary.leavingSoon());
        assertEquals(LocalDate.of(2026, 12, 12), summary.leavingOn());
    }

    /**
     * Run 31 AC-4 (spec.md "Summaries"). Rule: a game that is not leaving soon has no leavingOn.
     * Sends: a search over one visible game ending in 15 days.
     * Expects: its slug; leavingSoon false; leavingOn null.
     */
    @Test
    void summary_stayingGame_hasNullLeavingOn() {
        Game game = rowGame("Staying Game", GameStatus.PUBLISHED, LocalDate.of(2026, 3, 27),
                NOW.minus(days(365)), NOW.plus(days(15)));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GameSummaryResponse summary = gameService.searchGames(NO_FILTERS).content().get(0);

        assertEquals("staying-game", summary.slug());
        assertFalse(summary.leavingSoon());
        assertNull(summary.leavingOn());
    }

    /**
     * Run 31 AC-4. Rule: the rows use the same summaries, so the featured game carries its slug
     * and leavingOn too.
     * Sends: rows(empty popular) over one visible game ending 2026-12-12T01:00:00Z.
     * Expects: featured slug "ember-wastes-run" and leavingOn 2026-12-12.
     */
    @Test
    void rows_featured_carriesSlugAndLeavingOn() {
        Game game = rowGame(EMBER, GameStatus.PUBLISHED, LocalDate.of(2026, 3, 27),
                NOW.minus(days(365)), Instant.parse("2026-12-12T01:00:00Z"));
        when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(game));

        GameRowsResponse rows = gameService.rows(List.of());

        assertNotNull(rows.featured());
        assertEquals("ember-wastes-run", rows.featured().slug());
        assertEquals(LocalDate.of(2026, 12, 12), rows.featured().leavingOn());
    }

    /**
     * Run 35 AC-6 (spec.md "Contract", Catalog). Rule: the detail response carries leavingOn by
     * the same rule as the summaries: the UTC date of the licence end when the game is leaving soon.
     * Sends: getVisibleGame(5) for a visible game whose licence ends at 2026-12-12T01:00:00Z
     * (3 days 13 hours after NOW; still the 11th in US time zones).
     * Expects: leavingSoon true; leavingOn 2026-12-12.
     */
    @Test
    void detail_leavingGame_carriesLeavingOn() {
        Game game = rowGame(EMBER, GameStatus.PUBLISHED, LocalDate.of(2026, 3, 27),
                NOW.minus(days(365)), Instant.parse("2026-12-12T01:00:00Z"));
        when(gameRepository.findById(5L)).thenReturn(Optional.of(game));

        GameDetailResponse detail = gameService.getVisibleGame(5L);

        assertTrue(detail.leavingSoon());
        assertEquals(LocalDate.of(2026, 12, 12), detail.leavingOn());
    }

    /**
     * Run 35 AC-6 (spec.md "Contract", Catalog). Rule: a game that is not leaving soon has no
     * leavingOn in its detail.
     * Sends: getVisibleGame(6) for a visible game ending in 15 days.
     * Expects: leavingSoon false; leavingOn null.
     */
    @Test
    void detail_stayingGame_hasNullLeavingOn() {
        Game game = rowGame("Staying Game", GameStatus.PUBLISHED, LocalDate.of(2026, 3, 27),
                NOW.minus(days(365)), NOW.plus(days(15)));
        when(gameRepository.findById(6L)).thenReturn(Optional.of(game));

        GameDetailResponse detail = gameService.getVisibleGame(6L);

        assertFalse(detail.leavingSoon());
        assertNull(detail.leavingOn());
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
     * Builds a game of the given tier, permitted in US, EU and UK, with no genres. The tier is one
     * schedule entry in effect since 2000-01-01, so it is the game's current tier at NOW.
     *
     * @return a game with the given title, status, licensing window and tier
     */
    private static Game game(String title, GameStatus status, Instant licenseStart, Instant licenseEnd, int tierRank) {
        Game game = gameWithoutSchedule(title, status, licenseStart, licenseEnd);
        game.addTierEntry(tierRank, SCHEDULE_START, SCHEDULE_START);
        return game;
    }

    /**
     * Builds a PUBLISHED game licensed from a year before NOW to a year after, permitted in US, EU
     * and UK, with no genres and no tier schedule entry yet (each test adds its own entries).
     *
     * @return a visible-in-every-other-way game with an empty tier schedule
     */
    private static Game scheduledGame(String title) {
        return gameWithoutSchedule(title, GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
    }

    /**
     * Builds a game with no tier schedule entry, permitted in US, EU and UK, with no genres.
     *
     * @return a game with the given title, status and licensing window
     */
    private static Game gameWithoutSchedule(String title, GameStatus status, Instant licenseStart, Instant licenseEnd) {
        return new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.", "Long text.",
                "Publisher", "Developer", LocalDate.of(2026, 1, 1), "https://placehold.co/400x225",
                status, licenseStart, licenseEnd, new HashSet<>(), new HashSet<>(Set.of("US", "EU", "UK")));
    }

    /**
     * Builds a visible (PUBLISHED, licensed a year either side of NOW) game of the given tier and
     * release date, permitted in US, EU and UK, with no genres. Search tests need different
     * release dates to prove the ordering.
     *
     * @return a visible game with the given title, tier and release date
     */
    private static Game gameReleased(String title, int tierRank, LocalDate releaseDate) {
        Game game = new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.",
                "Long text.", "Publisher", "Developer", releaseDate, "https://placehold.co/400x225",
                GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)), new HashSet<>(),
                new HashSet<>(Set.of("US", "EU", "UK")));
        game.addTierEntry(tierRank, SCHEDULE_START, SCHEDULE_START);
        return game;
    }

    /**
     * Builds a tier-1 game with the given status, release date and licensing window, permitted in
     * US, EU and UK, with no genres. The home page rows need both dates to differ per game.
     *
     * @return a game with its tier in effect since 2000-01-01
     */
    private static Game rowGame(String title, GameStatus status, LocalDate releaseDate,
                                Instant licenseStart, Instant licenseEnd) {
        Game game = new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.",
                "Long text.", "Publisher", "Developer", releaseDate, "https://placehold.co/400x225",
                status, licenseStart, licenseEnd, new HashSet<>(), new HashSet<>(Set.of("US", "EU", "UK")));
        game.addTierEntry(1, SCHEDULE_START, SCHEDULE_START);
        return game;
    }

    /**
     * @param summaries game summaries
     * @return their titles, in the same order
     */
    private static List<String> titles(List<GameSummaryResponse> summaries) {
        List<String> titles = new ArrayList<>();
        for (GameSummaryResponse summary : summaries) {
            titles.add(summary.title());
        }
        return titles;
    }
}
