package com.gameflix.catalog;

import org.springframework.dao.DataIntegrityViolationException;
import com.gameflix.catalog.dto.GamePlayCount;
import com.gameflix.catalog.dto.GameSummaryResponse;
import com.gameflix.catalog.dto.PlayHistoryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PlayHistoryService}: record a play, list a profile's history, the
 * "popular" list and the profile library delete (run 14-play-history, spec.md AC-1, AC-2, AC-3;
 * idea.md "Done when" 2 and 3; docs/SPEC-R2.md sections 6.3 and 6.5; REQ-CAT-007, 008, 019;
 * REQ-ACC-035).
 *
 * <p>The play history repository is a Mockito mock backed by a small in-memory map, so "one row,
 * count 2" can be checked without MySQL. The game repository is a mock too, and the real
 * {@link GameService} decides visibility with a fixed clock, so "now" never moves.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class PlayHistoryServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // An earlier moment: when a game was first played in the "repeat play" test.
    private static final Instant EARLIER = NOW.minus(Duration.ofDays(3));

    // Every fixture game has one tier entry in effect since this moment, as the V3 migration gives.
    private static final Instant SCHEDULE_START = Instant.parse("2000-01-01T00:00:00Z");

    // The account and its two profiles of idea.md.
    private static final Long USER_ID = 7L;
    private static final Long PROFILE_ID = 40L;
    private static final Long OTHER_PROFILE_ID = 41L;

    // The signed-in caller with profile 40 selected.
    private static final CurrentUser CALLER = new CurrentUser(USER_ID, "USER", "US", PROFILE_ID);

    // The same account with no profile selected.
    private static final CurrentUser NO_PROFILE = new CurrentUser(USER_ID, "USER", "US", null);

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private PlayHistoryRepository playHistoryRepository;

    @Mock
    private FavoriteRepository favoriteRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    private PlayHistoryService playHistoryService;

    // The "table" behind the mocked play history repository: key → row.
    private final Map<PlayHistory.Key, PlayHistory> rows = new LinkedHashMap<>();

    /**
     * Builds the real services with the mocks and a clock that always says {@link #NOW}, and makes
     * the play history repository's save and findById work on {@link #rows}. The stubs are
     * lenient because each test uses only some of them.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        GameService gameService = new GameService(gameRepository, genreRepository, fixedClock);
        playHistoryService = new PlayHistoryService(playHistoryRepository, favoriteRepository, gameRepository,
                gameService, fixedClock);

        lenient().when(playHistoryRepository.save(any(PlayHistory.class))).thenAnswer(call -> {
            PlayHistory row = call.getArgument(0);
            // The key is built from the getters the contract names.
            rows.put(new PlayHistory.Key(row.getProfileId(), row.getGameId()), row);
            return row;
        });
        lenient().when(playHistoryRepository.findById(any(PlayHistory.Key.class)))
                .thenAnswer(call -> Optional.ofNullable(rows.get(call.getArgument(0))));
        lenient().when(playHistoryRepository.existsById(any(PlayHistory.Key.class)))
                .thenAnswer(call -> rows.containsKey(call.getArgument(0)));
    }

    // ------------------------------------------------------------------ recordPlay

    /**
     * Rule AC-1 (idea.md "Behavior" 1): the first play of a game creates the row with count 1.
     * Sends: recordPlay(user 7, profile 40, game 3), no row yet, game 3 visible.
     * Expects: one row (40, 3) saved for user 7 with play_count 1 and first = last = NOW.
     */
    @Test
    void firstPlay_savesRowWithCountOne() {
        stubGames(visibleGame(3L, "Ember Wastes Run"));

        playHistoryService.recordPlay(CALLER, 3L);

        verify(playHistoryRepository, times(1)).save(any(PlayHistory.class));
        assertEquals(1, rows.size());
        PlayHistory row = rows.get(new PlayHistory.Key(PROFILE_ID, 3L));
        assertEquals(PROFILE_ID, row.getProfileId());
        assertEquals(3L, row.getGameId());
        assertEquals(USER_ID, row.getUserId());
        assertEquals(1, row.getPlayCount());
        assertEquals(NOW, row.getFirstPlayedAt());
        assertEquals(NOW, row.getLastPlayedAt());
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1): a later play adds one to the count and moves
     * last_played_at; first_played_at stays.
     * Sends: recordPlay(user 7, profile 40, game 3) when row (40, 3) exists, first played EARLIER
     * with count 1.
     * Expects: the row saved with play_count 2, lastPlayedAt NOW, firstPlayedAt still EARLIER.
     */
    @Test
    void repeatPlay_addsOneAndMovesLastPlayedAt() {
        stubGames(visibleGame(3L, "Ember Wastes Run"));
        rows.put(new PlayHistory.Key(PROFILE_ID, 3L), new PlayHistory(PROFILE_ID, 3L, USER_ID, EARLIER));

        playHistoryService.recordPlay(CALLER, 3L);

        verify(playHistoryRepository).save(any(PlayHistory.class));
        assertEquals(1, rows.size());
        PlayHistory row = rows.get(new PlayHistory.Key(PROFILE_ID, 3L));
        assertEquals(2, row.getPlayCount());
        assertEquals(NOW, row.getLastPlayedAt());
        assertEquals(EARLIER, row.getFirstPlayedAt());
    }

    /**
     * Run 14 review. Rule: two first plays at the same moment do not fail; the second counts as a
     * repeat play.
     * Sends: recordPlay where findById first finds nothing, the insert hits the primary key
     * (DataIntegrityViolationException), and a second findById finds the row saved by the other
     * request (count 1, first played EARLIER).
     * Expects: no exception; the row is saved with play_count 2 and lastPlayedAt NOW.
     */
    @Test
    void firstPlayRace_countsAsRepeat() {
        stubGames(visibleGame(3L, "Ember Wastes Run"));
        PlayHistory savedByTheOther = new PlayHistory(PROFILE_ID, 3L, USER_ID, EARLIER);
        when(playHistoryRepository.findById(new PlayHistory.Key(PROFILE_ID, 3L)))
                .thenReturn(Optional.empty(), Optional.of(savedByTheOther));
        when(playHistoryRepository.save(any(PlayHistory.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"))
                .thenAnswer(call -> call.getArgument(0));

        playHistoryService.recordPlay(CALLER, 3L);

        assertEquals(2, savedByTheOther.getPlayCount());
        assertEquals(NOW, savedByTheOther.getLastPlayedAt());
    }

    /**
     * Rule (spec.md contract, recordPlay): an unknown game cannot be recorded.
     * Sends: recordPlay(profile 40, game 99) where no game 99 exists.
     * Expects: GameNotFoundException; nothing saved.
     */
    @Test
    void recordPlay_unknownGame_isRefused() {
        lenient().when(gameRepository.findById(99L)).thenReturn(Optional.empty());
        lenient().when(gameRepository.existsById(99L)).thenReturn(false);

        assertThrows(GameNotFoundException.class, () -> playHistoryService.recordPlay(CALLER, 99L));

        verify(playHistoryRepository, never()).save(any(PlayHistory.class));
        assertTrue(rows.isEmpty());
    }

    /**
     * Rule (spec.md contract, recordPlay): a missing game id is treated as an unknown game.
     * Sends: recordPlay(profile 40, null).
     * Expects: GameNotFoundException; nothing saved.
     */
    @Test
    void recordPlay_nullGameId_isRefused() {
        assertThrows(GameNotFoundException.class, () -> playHistoryService.recordPlay(CALLER, null));

        verify(playHistoryRepository, never()).save(any(PlayHistory.class));
    }

    /**
     * Rule AC-1 (idea.md "Failure cases"): recording a play needs a selected profile.
     * Sends: recordPlay(..., game 3) with profileId null.
     * Expects: ProfileRequiredException; the play history repository is never touched.
     */
    @Test
    void recordPlay_withoutProfile_isRefused() {
        assertThrows(ProfileRequiredException.class, () -> playHistoryService.recordPlay(NO_PROFILE, 3L));

        verifyNoInteractions(playHistoryRepository);
    }

    // ------------------------------------------------------------------ list

    /**
     * Rule AC-1 (idea.md "Behavior" 2): the list is newest lastPlayedAt first, and a game past
     * its license stays with available false.
     * Sends: list(profile 40) where the repository returns game 3 (last played NOW, 2 plays) then
     * game 4 (last played EARLIER, 1 play); game 4's license ended yesterday.
     * Expects: [3, 4]; game 3 with its title, cover, lastPlayedAt NOW, playCount 2, available
     * true; game 4 with available false.
     */
    @Test
    void list_isNewestFirst_andKeepsGamesThatLeftAsUnavailable() {
        Game visible = visibleGame(3L, "Ember Wastes Run");
        Game left = game(4L, "Gone Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.minus(days(1)),
                LocalDate.of(2026, 1, 1));
        stubGames(visible, left);
        PlayHistory playedTwice = new PlayHistory(PROFILE_ID, 3L, USER_ID, EARLIER);
        playedTwice.recordPlay(NOW);
        when(playHistoryRepository.findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(USER_ID, PROFILE_ID))
                .thenReturn(List.of(playedTwice, new PlayHistory(PROFILE_ID, 4L, USER_ID, EARLIER)));

        List<PlayHistoryResponse> history = playHistoryService.list(CALLER);

        assertEquals(2, history.size());
        PlayHistoryResponse first = history.get(0);
        PlayHistoryResponse second = history.get(1);
        assertEquals(3L, first.gameId());
        assertEquals("Ember Wastes Run", first.title());
        assertEquals("https://placehold.co/400x225", first.coverImage());
        assertEquals(NOW, first.lastPlayedAt());
        assertEquals(2, first.playCount());
        assertTrue(first.available(), "a visible game is available");
        assertEquals(4L, second.gameId());
        assertEquals("Gone Game", second.title());
        assertEquals(EARLIER, second.lastPlayedAt());
        assertEquals(1, second.playCount());
        assertFalse(second.available(), "a game whose license ended is no longer available");
    }

    /**
     * Rule AC-1: the history belongs to the caller's account AND selected profile.
     * Sends: list(user 7, profile 40); the repository has no rows.
     * Expects: the repository queried with exactly (7, 40); an empty list.
     */
    @Test
    void list_queriesByUserAndProfile() {
        when(playHistoryRepository.findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(USER_ID, PROFILE_ID))
                .thenReturn(List.of());

        assertTrue(playHistoryService.list(CALLER).isEmpty());

        verify(playHistoryRepository).findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(7L, 40L);
    }

    /**
     * Rule AC-1 (idea.md "Failure cases"): listing needs a selected profile.
     * Sends: list(...) with profileId null.
     * Expects: ProfileRequiredException; the play history repository is never touched.
     */
    @Test
    void list_withoutProfile_isRefused() {
        assertThrows(ProfileRequiredException.class, () -> playHistoryService.list(NO_PROFILE));

        verifyNoInteractions(playHistoryRepository);
    }

    // ------------------------------------------------------------------ popular

    /**
     * Rule AC-2 (idea.md "Behavior" 3): popular is ordered by total plays (high first), ties by
     * newest release; at most 4; a hidden game never appears, however often it was played.
     * Sends: popular() with games E (5, DRAFT, 100 plays), B (2, released June, 5 plays),
     * C (3, May, 9 plays), A (1, March, 5 plays), D (4, January, never played), F (6, 2025, never
     * played).
     * Expects: [3, 2, 1, 4]: C by plays; B before A because B is newer; D before F because D is
     * newer; E left out; summaries carry title and tier 1.
     */
    @Test
    void popular_ordersByPlaysThenNewestRelease_maxFour_noHiddenGames() {
        stubAllGames(
                game(5L, "Hidden Hit", GameStatus.DRAFT, NOW.minus(days(365)), NOW.plus(days(365)),
                        LocalDate.of(2026, 7, 1)),
                visibleGame(2L, "Bravo", LocalDate.of(2026, 6, 1)),
                visibleGame(3L, "Charlie", LocalDate.of(2026, 5, 1)),
                visibleGame(1L, "Alpha", LocalDate.of(2026, 3, 1)),
                visibleGame(4L, "Delta", LocalDate.of(2026, 1, 1)),
                visibleGame(6L, "Foxtrot", LocalDate.of(2025, 1, 1)));
        when(playHistoryRepository.totalPlaysPerGame()).thenReturn(List.of(
                new GamePlayCount(5L, 100L),
                new GamePlayCount(1L, 5L),
                new GamePlayCount(2L, 5L),
                new GamePlayCount(3L, 9L)));

        List<GameSummaryResponse> popular = playHistoryService.popular();

        assertEquals(List.of(3L, 2L, 1L, 4L), ids(popular));
        assertEquals("Charlie", popular.get(0).title());
        assertEquals(1, popular.get(0).tierRequired());
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 3): with no history at all, popular is the 4 newest visible
     * games.
     * Sends: popular() with no play counts; games E (hidden, newest), B, C, A, D, F as above.
     * Expects: [2, 3, 1, 4], the four newest visible games, newest first.
     */
    @Test
    void popular_withNoHistory_isTheFourNewestVisibleGames() {
        stubAllGames(
                game(5L, "Hidden Hit", GameStatus.DRAFT, NOW.minus(days(365)), NOW.plus(days(365)),
                        LocalDate.of(2026, 7, 1)),
                visibleGame(2L, "Bravo", LocalDate.of(2026, 6, 1)),
                visibleGame(3L, "Charlie", LocalDate.of(2026, 5, 1)),
                visibleGame(1L, "Alpha", LocalDate.of(2026, 3, 1)),
                visibleGame(4L, "Delta", LocalDate.of(2026, 1, 1)),
                visibleGame(6L, "Foxtrot", LocalDate.of(2025, 1, 1)));
        when(playHistoryRepository.totalPlaysPerGame()).thenReturn(List.of());

        assertEquals(List.of(2L, 3L, 1L, 4L), ids(playHistoryService.popular()));
    }

    // ------------------------------------------------------------------ deleteLibrary

    /**
     * Rule AC-3 (idea.md "Behavior" 4; REQ-ACC-035): the library delete removes favorites and
     * history of the given profile, only where user_id is the CALLER's own account.
     * Sends: deleteLibrary(user 7 with profile 40 selected, profile 41).
     * Expects: favoriteRepository.deleteByUserAndProfile(7, 41) and
     * playHistoryRepository.deleteByUserAndProfile(7, 41); never with any other user id.
     */
    @Test
    void deleteLibrary_deletesOnlyTheCallersRows() {
        playHistoryService.deleteLibrary(CALLER, OTHER_PROFILE_ID);

        verify(favoriteRepository).deleteByUserAndProfile(7L, 41L);
        verify(playHistoryRepository).deleteByUserAndProfile(7L, 41L);
        verify(favoriteRepository, never()).deleteByUserAndProfile(longThat(id -> id != 7L), anyLong());
        verify(playHistoryRepository, never()).deleteByUserAndProfile(longThat(id -> id != 7L), anyLong());
    }

    /**
     * Rule AC-3: another account's token deletes only that account's rows, so it cannot touch
     * user 7's profile 41.
     * Sends: deleteLibrary(user 8, profile 41).
     * Expects: both deletes called with (8, 41); never with user 7.
     */
    @Test
    void deleteLibrary_byAnotherAccount_usesThatAccountsId() {
        CurrentUser otherAccount = new CurrentUser(8L, "USER", "US", 50L);

        playHistoryService.deleteLibrary(otherAccount, OTHER_PROFILE_ID);

        verify(favoriteRepository).deleteByUserAndProfile(8L, 41L);
        verify(playHistoryRepository).deleteByUserAndProfile(8L, 41L);
        verify(favoriteRepository, never()).deleteByUserAndProfile(eq(7L), anyLong());
        verify(playHistoryRepository, never()).deleteByUserAndProfile(eq(7L), anyLong());
    }

    // ------------------------------------------------------------------ helpers

    /** @return a Duration of the given number of days */
    private static Duration days(long count) {
        return Duration.ofDays(count);
    }

    /** @return the game ids of the summaries, in order */
    private static List<Long> ids(List<GameSummaryResponse> summaries) {
        List<Long> ids = new ArrayList<>();
        for (GameSummaryResponse summary : summaries) {
            ids.add(summary.gameId());
        }
        return ids;
    }

    /**
     * Lets the game repository find these games one by one or all together, whichever the
     * service uses. Lenient because only one of the ways is used.
     */
    private void stubGames(Game... games) {
        List<Game> all = new ArrayList<>();
        for (Game game : games) {
            lenient().when(gameRepository.findById(game.getId())).thenReturn(Optional.of(game));
            lenient().when(gameRepository.existsById(game.getId())).thenReturn(true);
            all.add(game);
        }
        lenient().when(gameRepository.findAllById(any())).thenReturn(all);
    }

    /**
     * Stubs every way of reading all games: newest release first (the given order), plain
     * findAll, and one by one.
     *
     * @param newestFirst the games, already in newest-release order
     */
    private void stubAllGames(Game... newestFirst) {
        stubGames(newestFirst);
        lenient().when(gameRepository.findAllByOrderByReleaseDateDescIdAsc()).thenReturn(List.of(newestFirst));
        lenient().when(gameRepository.findAll()).thenReturn(List.of(newestFirst));
    }

    /** @return a PUBLISHED tier-1 game licensed a year either side of NOW, released 2026-01-01 */
    private static Game visibleGame(Long id, String title) {
        return visibleGame(id, title, LocalDate.of(2026, 1, 1));
    }

    /** @return a PUBLISHED tier-1 game licensed a year either side of NOW */
    private static Game visibleGame(Long id, String title, LocalDate releaseDate) {
        return game(id, title, GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)), releaseDate);
    }

    /**
     * Builds a tier-1 game with the given id, permitted in US, EU and UK, with no genres. The id
     * is set by reflection because only the database assigns it in the real application.
     *
     * @return a game with the given id, title, status, licensing window and release date
     */
    private static Game game(Long id, String title, GameStatus status, Instant licenseStart, Instant licenseEnd,
                             LocalDate releaseDate) {
        Game game = new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.",
                "Long text.", "Publisher", "Developer", releaseDate, "https://placehold.co/400x225",
                status, licenseStart, licenseEnd, new HashSet<>(), new HashSet<>(Set.of("US", "EU", "UK")));
        game.addTierEntry(1, SCHEDULE_START, SCHEDULE_START);
        ReflectionTestUtils.setField(game, "id", id);
        return game;
    }
}
