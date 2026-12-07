package com.gameflix.catalog;

import com.gameflix.catalog.dto.FavoriteResponse;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link FavoriteService}: add, remove and list a profile's favorites (run
 * 13-favorites, spec.md AC-1 and AC-2; idea.md "Done when" 2; docs/SPEC-R2.md section 6.2;
 * REQ-CAT-012, 013).
 *
 * <p>The favorite repository is a Mockito mock backed by a small in-memory map, so "one row" and
 * "row gone" can be checked without MySQL. The game repository is a mock too, and the real
 * {@link GameService} decides visibility with a fixed clock, so "now" never moves.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class FavoriteServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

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
    private FavoriteRepository favoriteRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    private FavoriteService favoriteService;

    // The "table" behind the mocked favorite repository: key → row.
    private final Map<Favorite.Key, Favorite> rows = new LinkedHashMap<>();

    /**
     * Builds the real services with the mocks and a clock that always says {@link #NOW}, and makes
     * the favorite repository's save, exists, find and delete methods work on {@link #rows}.
     * The stubs are lenient because each test uses only some of them.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        GameService gameService = new GameService(gameRepository, genreRepository, fixedClock);
        favoriteService = new FavoriteService(favoriteRepository, gameRepository, gameService, fixedClock);

        lenient().when(favoriteRepository.save(any(Favorite.class))).thenAnswer(call -> {
            Favorite favorite = call.getArgument(0);
            rows.put(favorite.getId(), favorite);
            return favorite;
        });
        lenient().when(favoriteRepository.existsById(any(Favorite.Key.class)))
                .thenAnswer(call -> rows.containsKey(call.getArgument(0)));
        lenient().when(favoriteRepository.findById(any(Favorite.Key.class)))
                .thenAnswer(call -> Optional.ofNullable(rows.get(call.getArgument(0))));
        lenient().doAnswer(call -> rows.remove(call.getArgument(0)))
                .when(favoriteRepository).deleteById(any(Favorite.Key.class));
        lenient().doAnswer(call -> {
            Favorite favorite = call.getArgument(0);
            return rows.remove(favorite.getId());
        }).when(favoriteRepository).delete(any(Favorite.class));
    }

    // ------------------------------------------------------------------ add

    /**
     * Rule AC-1 (idea.md "Behavior" 1): adding the same game twice keeps one row, and the second
     * add leaves the first row's created_at as it was.
     * Sends: add(profile 40, game 3) twice, game 3 visible.
     * Expects: save called once; one row (40, 3) for user 7, created at NOW.
     */
    @Test
    void addTwice_keepsOneRow() {
        Game game = visibleGame(3L, "Ember Wastes Run");
        when(gameRepository.findById(3L)).thenReturn(Optional.of(game));

        favoriteService.add(CALLER, 3L);
        favoriteService.add(CALLER, 3L);

        verify(favoriteRepository, times(1)).save(any(Favorite.class));
        assertEquals(1, rows.size());
        Favorite row = rows.get(new Favorite.Key(PROFILE_ID, 3L));
        assertEquals(PROFILE_ID, row.getProfileId());
        assertEquals(3L, row.getGameId());
        assertEquals(USER_ID, row.getUserId());
        assertEquals(NOW, row.getCreatedAt());
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 6): a DRAFT game cannot be favorited.
     * Sends: add(profile 40, game 3) where game 3 is DRAFT inside its license window.
     * Expects: GameNotFoundException; nothing saved.
     */
    @Test
    void addDraftGame_isRefused() {
        Game draft = game(3L, "Draft Game", GameStatus.DRAFT, NOW.minus(days(365)), NOW.plus(days(365)));
        when(gameRepository.findById(3L)).thenReturn(Optional.of(draft));

        assertThrows(GameNotFoundException.class, () -> favoriteService.add(CALLER, 3L));

        verify(favoriteRepository, never()).save(any(Favorite.class));
        assertTrue(rows.isEmpty());
    }

    /**
     * Rule AC-1: a game whose license has ended (outside its window) cannot be favorited.
     * Sends: add(profile 40, game 3) where game 3's license ended yesterday.
     * Expects: GameNotFoundException; nothing saved.
     */
    @Test
    void addGameOutsideLicense_isRefused() {
        Game expired = game(3L, "Expired Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.minus(days(1)));
        when(gameRepository.findById(3L)).thenReturn(Optional.of(expired));

        assertThrows(GameNotFoundException.class, () -> favoriteService.add(CALLER, 3L));

        verify(favoriteRepository, never()).save(any(Favorite.class));
        assertTrue(rows.isEmpty());
    }

    /**
     * Rule AC-1: an unknown game id cannot be favorited.
     * Sends: add(profile 40, game 99) where no game 99 exists.
     * Expects: GameNotFoundException; nothing saved.
     */
    @Test
    void addUnknownGame_isRefused() {
        when(gameRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(GameNotFoundException.class, () -> favoriteService.add(CALLER, 99L));

        verify(favoriteRepository, never()).save(any(Favorite.class));
        assertTrue(rows.isEmpty());
    }

    // ------------------------------------------------------------------ remove

    /**
     * Rule AC-1 (idea.md "Behavior" 3 and 6): remove deletes this profile's row only.
     * Sends: remove(profile 40, game 3) while rows (40, 3) and (41, 3) exist.
     * Expects: (40, 3) gone; (41, 3), the other profile's favorite, still there.
     */
    @Test
    void remove_deletesOnlyThisProfilesRow() {
        rows.put(new Favorite.Key(PROFILE_ID, 3L), new Favorite(PROFILE_ID, 3L, USER_ID, NOW));
        rows.put(new Favorite.Key(OTHER_PROFILE_ID, 3L), new Favorite(OTHER_PROFILE_ID, 3L, USER_ID, NOW));

        favoriteService.remove(CALLER, 3L);

        assertFalse(rows.containsKey(new Favorite.Key(PROFILE_ID, 3L)), "profile 40's favorite must be gone");
        assertTrue(rows.containsKey(new Favorite.Key(OTHER_PROFILE_ID, 3L)), "profile 41's favorite must stay");
    }

    /**
     * Run 13 review. Rule (SECURITY): remove deletes only a row of the caller's own account.
     * Sends: remove(user 7, profile 40, game 3) where the row (40, 3) belongs to user 99.
     * Expects: the row is still there.
     */
    @Test
    void remove_leavesAnotherAccountsRow() {
        rows.put(new Favorite.Key(PROFILE_ID, 3L), new Favorite(PROFILE_ID, 3L, 99L, NOW));

        favoriteService.remove(CALLER, 3L);

        assertTrue(rows.containsKey(new Favorite.Key(PROFILE_ID, 3L)), "another account's row must stay");
    }

    /**
     * Rule (spec.md contract, remove "204 either way"): removing a game that is not a favorite
     * does not fail.
     * Sends: remove(profile 40, game 3) with no rows at all.
     * Expects: no exception; still no rows.
     */
    @Test
    void remove_whenNotAFavorite_doesNothing() {
        favoriteService.remove(CALLER, 3L);

        assertTrue(rows.isEmpty());
    }

    // ------------------------------------------------------------------ list

    /**
     * Rule AC-1 (idea.md "Behavior" 2 and 4): the list is newest first; a visible game is
     * available, and a game whose license has since ended stays in the list as unavailable.
     * Sends: list(profile 40) where the repository returns game 3 (favorited at NOW) then game 4
     * (favorited a day earlier); game 3 is visible tier 1, game 4's license ended yesterday.
     * Expects: [3, 4]; game 3 available true with its title, tier 1 and genres; game 4 available false.
     */
    @Test
    void list_isNewestFirst_andMarksGamesThatLeftAsUnavailable() {
        Game visible = visibleGame(3L, "Ember Wastes Run");
        Game left = game(4L, "Gone Game", GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.minus(days(1)));
        stubGames(visible, left);
        when(favoriteRepository.findByUserIdAndIdProfileIdOrderByCreatedAtDesc(USER_ID, PROFILE_ID))
                .thenReturn(List.of(
                        new Favorite(PROFILE_ID, 3L, USER_ID, NOW),
                        new Favorite(PROFILE_ID, 4L, USER_ID, NOW.minus(days(1)))));

        List<FavoriteResponse> favorites = favoriteService.list(CALLER);

        assertEquals(2, favorites.size());
        FavoriteResponse first = favorites.get(0);
        FavoriteResponse second = favorites.get(1);
        assertEquals(3L, first.gameId());
        assertEquals("Ember Wastes Run", first.title());
        assertEquals(Integer.valueOf(1), first.tierRequired());
        assertEquals(List.of(), first.genres());
        assertTrue(first.available(), "a visible game is available");
        assertEquals(4L, second.gameId());
        assertEquals("Gone Game", second.title());
        assertFalse(second.available(), "a game whose license ended is no longer available");
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 5): the list belongs to the caller's account AND selected
     * profile, so profile 41 of the same account asks for its own list.
     * Sends: list(user 7, profile 40), then list(user 7, profile 41); the repository has no rows.
     * Expects: the repository queried with (7, 40) and with (7, 41); both lists empty.
     */
    @Test
    void list_queriesByUserAndProfile() {
        CurrentUser otherProfile = new CurrentUser(USER_ID, "USER", "US", OTHER_PROFILE_ID);
        when(favoriteRepository.findByUserIdAndIdProfileIdOrderByCreatedAtDesc(USER_ID, PROFILE_ID))
                .thenReturn(List.of());
        when(favoriteRepository.findByUserIdAndIdProfileIdOrderByCreatedAtDesc(USER_ID, OTHER_PROFILE_ID))
                .thenReturn(List.of());

        assertTrue(favoriteService.list(CALLER).isEmpty());
        assertTrue(favoriteService.list(otherProfile).isEmpty());

        verify(favoriteRepository).findByUserIdAndIdProfileIdOrderByCreatedAtDesc(7L, 40L);
        verify(favoriteRepository).findByUserIdAndIdProfileIdOrderByCreatedAtDesc(7L, 41L);
    }

    // ------------------------------------------------------------------ no profile selected

    /**
     * Rule AC-2 (idea.md "Behavior" 5): listing needs a selected profile.
     * Sends: list(...) with profileId null.
     * Expects: ProfileRequiredException; the favorite repository is never touched.
     */
    @Test
    void list_withoutProfile_isRefused() {
        assertThrows(ProfileRequiredException.class, () -> favoriteService.list(NO_PROFILE));

        verifyNoInteractions(favoriteRepository);
    }

    /**
     * Rule AC-2: adding needs a selected profile.
     * Sends: add(..., game 3) with profileId null.
     * Expects: ProfileRequiredException; the favorite repository is never touched.
     */
    @Test
    void add_withoutProfile_isRefused() {
        assertThrows(ProfileRequiredException.class, () -> favoriteService.add(NO_PROFILE, 3L));

        verifyNoInteractions(favoriteRepository);
    }

    /**
     * Rule AC-2: removing needs a selected profile.
     * Sends: remove(..., game 3) with profileId null.
     * Expects: ProfileRequiredException; the favorite repository is never touched.
     */
    @Test
    void remove_withoutProfile_isRefused() {
        assertThrows(ProfileRequiredException.class, () -> favoriteService.remove(NO_PROFILE, 3L));

        verifyNoInteractions(favoriteRepository);
    }

    // ------------------------------------------------------------------ helpers

    /** @return a Duration of the given number of days */
    private static Duration days(long count) {
        return Duration.ofDays(count);
    }

    /**
     * Lets the game repository find these games one by one or all together, whichever the
     * service uses. Lenient because only one of the two ways is used.
     */
    private void stubGames(Game... games) {
        List<Game> all = new ArrayList<>();
        for (Game game : games) {
            lenient().when(gameRepository.findById(game.getId())).thenReturn(Optional.of(game));
            all.add(game);
        }
        lenient().when(gameRepository.findAllById(any())).thenReturn(all);
    }

    /** @return a PUBLISHED tier-1 game licensed a year either side of NOW */
    private static Game visibleGame(Long id, String title) {
        return game(id, title, GameStatus.PUBLISHED, NOW.minus(days(365)), NOW.plus(days(365)));
    }

    /**
     * Builds a tier-1 game with the given id, permitted in US, EU and UK, with no genres. The id
     * is set by reflection because only the database assigns it in the real application.
     *
     * @return a game with the given id, title, status and licensing window
     */
    private static Game game(Long id, String title, GameStatus status, Instant licenseStart, Instant licenseEnd) {
        Game game = new Game(title, title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'), "Short text.",
                "Long text.", "Publisher", "Developer", LocalDate.of(2026, 1, 1), "https://placehold.co/400x225",
                status, licenseStart, licenseEnd, new HashSet<>(), new HashSet<>(Set.of("US", "EU", "UK")));
        game.addTierEntry(1, SCHEDULE_START, SCHEDULE_START);
        ReflectionTestUtils.setField(game, "id", id);
        return game;
    }
}
