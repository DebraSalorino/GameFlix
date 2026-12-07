package com.gameflix.catalog;

import com.gameflix.catalog.dto.AdminGameDetail;
import com.gameflix.catalog.dto.AdminGamePageResponse;
import com.gameflix.catalog.dto.AdminGameRequest;
import com.gameflix.catalog.dto.TierEntryRequest;
import com.gameflix.catalog.dto.TierEntryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AdminGameService}: creating, editing, publishing, archiving and delisting
 * a game, and adding, changing and removing tier-schedule entries (run 20-admin-catalog, spec.md
 * AC-1 to AC-3 and AC-5; idea.md "Done when" 2, 3 and 5; docs/SPEC-R2.md section 6.6;
 * REQ-ADM-002, 003, 007 to 016).
 *
 * <p>Where it sits: no Spring and no database. The repositories and the {@link AuditService} are
 * Mockito mocks; the {@link GameService} is the real one, built over the same mocked repositories
 * (as in {@link GameServiceTest}), so "is the game visible to the public?" is answered by the
 * real visibility rule. The clock is fixed at {@link #NOW}.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
// @MockitoSettings(LENIENT): setUp prepares answers (save returns its argument, the slug is free,
// "Puzzle" exists) that a test which is refused early never reaches; lenient means an unused
// answer is not an error. Each test still checks exactly what it cares about.
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminGameServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The moment the fixture game's first tier entry took effect (well before NOW).
    private static final Instant SCHEDULE_START = Instant.parse("2000-01-01T00:00:00Z");

    // The administrator making every change, and the actor the audit rows must name.
    private static final CurrentUser ADMIN = new CurrentUser(1L, "ADMIN", "US", null);
    private static final AuditActor ADMIN_ACTOR = new AuditActor(1L, "ADMIN");

    // The game id the fixture game gets.
    private static final Long GAME_ID = 7L;

    // The licensing window of the example game: a year either side of NOW.
    private static final Instant LICENSE_START = NOW.minus(Duration.ofDays(365));
    private static final Instant LICENSE_END = NOW.plus(Duration.ofDays(365));

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    @Mock
    private TierScheduleEntryRepository tierScheduleEntryRepository;

    @Mock
    private AuditService auditService;

    // The one "Puzzle" genre the fake database knows.
    private final Genre puzzle = new Genre("Puzzle");

    // The real visibility rules, over the mocked repositories.
    private GameService gameService;

    private AdminGameService adminGameService;

    /**
     * Builds the real GameService and the AdminGameService with the mocks and a clock that always
     * says {@link #NOW}, and gives the mocks their usual answers: save returns what it was given,
     * the slug is free, and the genre "Puzzle" exists.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        gameService = new GameService(gameRepository, genreRepository, fixedClock);
        adminGameService = new AdminGameService(gameRepository, genreRepository, tierScheduleEntryRepository,
                gameService, auditService, fixedClock);

        // A save returns the same object, with an id as the database would give it. Since the run 20
        // review the service saves games with saveAndFlush (to catch a slug race), so both answer.
        when(gameRepository.save(any(Game.class))).thenAnswer(invocation -> withId(invocation.getArgument(0)));
        when(gameRepository.saveAndFlush(any(Game.class))).thenAnswer(invocation -> withId(invocation.getArgument(0)));
        when(tierScheduleEntryRepository.save(any(TierScheduleEntry.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(gameRepository.existsBySlug(anyString())).thenReturn(false);
        when(gameRepository.existsBySlugAndIdNot(anyString(), anyLong())).thenReturn(false);
        when(genreRepository.findByNameIn(any())).thenReturn(List.of(puzzle));
    }

    // ------------------------------------------------------------------ create

    /**
     * Rule AC-1 (idea.md "Behavior" 1): a new game starts as DRAFT, with exactly one tier entry
     * (the initial tier, effective now), the genres looked up by name, and one GAME_CREATED audit
     * row by the administrator.
     * Sends: createGame(admin, Frost Harbor request with initialTier 2, genres ["Puzzle"]).
     * Expects: the saved game is DRAFT, titled "Frost Harbor", slug "frost-harbor", genre Puzzle;
     * one schedule entry (tier 2, effective NOW); findByNameIn(["Puzzle"]) asked; the result says
     * DRAFT; auditService.record(admin, GAME_CREATED, GAME, ...) called once.
     */
    @Test
    void createGame_isDraftWithOneEntryEffectiveNow_andAudited() {
        AdminGameDetail detail = adminGameService.createGame(ADMIN, frostHarbor("Frost Harbor", 2));

        Game saved = lastSavedGame();
        assertEquals(GameStatus.DRAFT, saved.getStatus());
        assertEquals("Frost Harbor", saved.getTitle());
        assertEquals("frost-harbor", saved.getSlug());
        assertEquals(Set.of(puzzle), saved.getGenres());
        assertEquals(Set.of("US", "EU"), saved.getPermittedRegions());

        List<TierScheduleEntry> entries = allEntries(saved);
        assertEquals(1, entries.size(), "exactly one tier-schedule entry");
        assertEquals(2, entries.get(0).getTierRank());
        assertEquals(NOW, entries.get(0).getEffectiveFrom());

        verify(genreRepository).findByNameIn(List.of("Puzzle"));
        assertEquals("DRAFT", detail.status());
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), eq("GAME_CREATED"), eq("GAME"), any(),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-1: a new DRAFT game is not in the public catalog.
     * Sends: createGame(admin, Frost Harbor request), then GameService.isVisible(saved game, NOW).
     * Expects: false.
     */
    @Test
    void createGame_isNotVisibleToThePublic() {
        adminGameService.createGame(ADMIN, frostHarbor("Frost Harbor", 2));

        assertFalse(gameService.isVisible(lastSavedGame(), NOW));
    }

    /**
     * Rule (spec.md contract): the initial tier is required when creating.
     * Sends: createGame(admin, request with initialTier null).
     * Expects: RequestRefusedException 400 "Choose an initial tier"; nothing saved or audited.
     */
    @Test
    void createGame_withoutInitialTier_is400() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.createGame(ADMIN, frostHarbor("Frost Harbor", null)));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("Choose an initial tier", refused.getMessage());
        verify(gameRepository, never()).save(any(Game.class));
        verifyNoAudit();
    }

    /**
     * Rule AC-3 (idea.md "Failure cases"): licenseEnd before licenseStart is refused.
     * Sends: createGame(admin, request with licenseEnd one day before licenseStart).
     * Expects: RequestRefusedException 400 "The license must end after it starts"; nothing saved.
     */
    @Test
    void createGame_licenseEndBeforeStart_is400() {
        AdminGameRequest request = request("Frost Harbor", "frost-harbor", List.of("Puzzle"),
                LICENSE_START, LICENSE_START.minus(Duration.ofDays(1)), 2);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.createGame(ADMIN, request));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("The license must end after it starts", refused.getMessage());
        verify(gameRepository, never()).save(any(Game.class));
        verifyNoAudit();
    }

    /**
     * Rule (spec.md contract): every genre name must exist.
     * Sends: createGame(admin, genres ["Puzzle", "Nonsense"]) where findByNameIn finds only Puzzle.
     * Expects: RequestRefusedException 400 "Unknown genre"; nothing saved.
     */
    @Test
    void createGame_unknownGenre_is400() {
        AdminGameRequest request = request("Frost Harbor", "frost-harbor", List.of("Puzzle", "Nonsense"),
                LICENSE_START, LICENSE_END, 2);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.createGame(ADMIN, request));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("Unknown genre", refused.getMessage());
        verify(gameRepository, never()).save(any(Game.class));
    }

    /**
     * Rule AC-3 (idea.md "Failure cases"): a slug already in use is refused.
     * Sends: createGame(admin, slug "frost-harbor") where existsBySlug("frost-harbor") is true.
     * Expects: RequestRefusedException 409 "That slug is already in use"; nothing saved or audited.
     */
    @Test
    void createGame_duplicateSlug_is409() {
        when(gameRepository.existsBySlug("frost-harbor")).thenReturn(true);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.createGame(ADMIN, frostHarbor("Frost Harbor", 2)));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("That slug is already in use", refused.getMessage());
        verify(gameRepository, never()).save(any(Game.class));
        verifyNoAudit();
    }

    // ------------------------------------------------------------------ status and delist

    /**
     * Rule AC-1 (idea.md "Behavior" 2): publishing a DRAFT game makes it public.
     * Sends: changeStatus(admin, 7, PUBLISHED) on a DRAFT game whose license is open and whose tier
     * is in effect; then GameService.isVisible(game, NOW).
     * Expects: status PUBLISHED; visible; audit GAME_STATUS_CHANGED before {"status": DRAFT},
     * after {"status": PUBLISHED}.
     */
    @Test
    void changeStatus_published_makesTheGameVisible() {
        Game game = storedGame(GameStatus.DRAFT);

        AdminGameDetail detail = adminGameService.changeStatus(ADMIN, GAME_ID, GameStatus.PUBLISHED);

        assertEquals(GameStatus.PUBLISHED, game.getStatus());
        assertEquals("PUBLISHED", detail.status());
        assertTrue(gameService.isVisible(game, NOW), "a published game in its window is public");

        AuditCall audit = onlyAudit();
        assertEquals("GAME_STATUS_CHANGED", audit.action);
        assertEquals("DRAFT", String.valueOf(audit.before.get("status")));
        assertEquals("PUBLISHED", String.valueOf(audit.after.get("status")));
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 2): archiving a published game removes it from the public.
     * Sends: changeStatus(admin, 7, ARCHIVED) on a PUBLISHED, visible game.
     * Expects: status ARCHIVED; GameService.isVisible false.
     */
    @Test
    void changeStatus_archived_hidesTheGame() {
        Game game = storedGame(GameStatus.PUBLISHED);
        assertTrue(gameService.isVisible(game, NOW), "precondition: visible before archiving");

        adminGameService.changeStatus(ADMIN, GAME_ID, GameStatus.ARCHIVED);

        assertEquals(GameStatus.ARCHIVED, game.getStatus());
        assertFalse(gameService.isVisible(game, NOW));
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 4; REQ-ADM-010): delisting sets the license end to now, so the
     * game leaves the public catalog.
     * Sends: delist(admin, 7) on a PUBLISHED, visible game licensed until a year from NOW.
     * Expects: licenseEnd NOW; not visible; audit GAME_DELISTED whose after licenseEnd is NOW.
     */
    @Test
    void delist_setsLicenseEndToNow_andHidesTheGame() {
        Game game = storedGame(GameStatus.PUBLISHED);

        AdminGameDetail detail = adminGameService.delist(ADMIN, GAME_ID);

        assertEquals(NOW, game.getLicenseEnd());
        assertEquals(NOW, detail.licenseEnd());
        assertFalse(gameService.isVisible(game, NOW));

        AuditCall audit = onlyAudit();
        assertEquals("GAME_DELISTED", audit.action);
        assertEquals(LICENSE_END.toString(), String.valueOf(audit.before.get("licenseEnd")));
        assertEquals(NOW.toString(), String.valueOf(audit.after.get("licenseEnd")));
    }

    /**
     * Rule (run 20 review): a license that has not started cannot be delisted, because its end
     * would come before its start.
     * Sends: delist(admin, 7) for a game whose license starts in 2030.
     * Expects: RequestRefusedException 409; the license end is unchanged; no audit.
     */
    @Test
    void delist_licenseNotStarted_is409() {
        Game game = storedGame(GameStatus.DRAFT);
        ReflectionTestUtils.setField(game, "licenseStart", NOW.plus(Duration.ofDays(1000)));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.delist(ADMIN, GAME_ID));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals(LICENSE_END, game.getLicenseEnd());
        verifyNoAudit();
    }

    /**
     * Rule (run 20 review): two creates with the same slug at the same moment both pass the
     * existsBySlug check; the database's unique index refuses the second, which must be a 409.
     * Sends: createGame with saveAndFlush throwing DataIntegrityViolationException.
     * Expects: RequestRefusedException 409 "That slug is already in use"; no audit.
     */
    @Test
    void createGame_slugTakenAtTheSameMoment_is409() {
        when(gameRepository.saveAndFlush(any(Game.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key uk_game_slug"));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.createGame(ADMIN, frostHarbor("Frost Harbor", 2)));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("That slug is already in use", refused.getMessage());
        verifyNoAudit();
    }

    // ------------------------------------------------------------------ update

    /**
     * Rule AC-5 (idea.md "Behavior" 3 and "Done when" 5): an update writes one audit row holding
     * only the fields that changed.
     * Sends: updateGame(admin, 7, the same request as the stored game but title "Frost Harbour").
     * Expects: the title is "Frost Harbour"; auditService.record called once with GAME_UPDATED,
     * resource GAME "7", before exactly {"title":"Frost Harbor"}, after exactly
     * {"title":"Frost Harbour"}.
     */
    @Test
    void updateGame_titleOnly_auditsOnlyTheTitle() {
        Game game = storedGame(GameStatus.DRAFT);

        AdminGameDetail detail = adminGameService.updateGame(ADMIN, GAME_ID, frostHarbor("Frost Harbour", null));

        assertEquals("Frost Harbour", game.getTitle());
        assertEquals("Frost Harbour", detail.title());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), eq("GAME_UPDATED"), eq("GAME"), eq("7"),
                eq(AuditOutcome.SUCCESS), before.capture(), after.capture());
        assertEquals(Map.of("title", "Frost Harbor"), before.getValue());
        assertEquals(Map.of("title", "Frost Harbour"), after.getValue());
    }

    /**
     * Rule (spec.md contract): an update that changes nothing writes no audit row.
     * Sends: updateGame(admin, 7, a request equal to the stored game).
     * Expects: auditService.record never called.
     */
    @Test
    void updateGame_noChange_writesNoAuditRow() {
        storedGame(GameStatus.DRAFT);

        adminGameService.updateGame(ADMIN, GAME_ID, frostHarbor("Frost Harbor", null));

        verifyNoAudit();
    }

    /**
     * Rule AC-3: a slug used by another game is refused on update.
     * Sends: updateGame(admin, 7, slug "ember-wastes-run") where existsBySlugAndIdNot is true.
     * Expects: RequestRefusedException 409 "That slug is already in use"; the slug is unchanged.
     */
    @Test
    void updateGame_slugTakenByAnotherGame_is409() {
        Game game = storedGame(GameStatus.DRAFT);
        when(gameRepository.existsBySlugAndIdNot("ember-wastes-run", GAME_ID)).thenReturn(true);
        AdminGameRequest request = request("Frost Harbor", "ember-wastes-run", List.of("Puzzle"),
                LICENSE_START, LICENSE_END, null);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateGame(ADMIN, GAME_ID, request));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("That slug is already in use", refused.getMessage());
        assertEquals("frost-harbor", game.getSlug());
        verifyNoAudit();
    }

    /**
     * Rule AC-3 (SPEC-R2 6.6, PUT): licenseEnd must be after licenseStart on update too.
     * Sends: updateGame(admin, 7, licenseEnd equal to licenseStart).
     * Expects: RequestRefusedException 400 "The license must end after it starts".
     */
    @Test
    void updateGame_licenseEndNotAfterStart_is400() {
        storedGame(GameStatus.DRAFT);
        AdminGameRequest request = request("Frost Harbor", "frost-harbor", List.of("Puzzle"),
                LICENSE_START, LICENSE_START, null);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateGame(ADMIN, GAME_ID, request));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("The license must end after it starts", refused.getMessage());
    }

    // ------------------------------------------------------------------ read

    /**
     * Rule (SPEC-R2 6.6, GET one): an unknown game is 404.
     * Sends: getGame(99) where findById(99) is empty.
     * Expects: GameNotFoundException.
     */
    @Test
    void getGame_unknown_throwsGameNotFound() {
        when(gameRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(GameNotFoundException.class, () -> adminGameService.getGame(99L));
    }

    /**
     * Rule (SPEC-R2 6.6, GET one): the full record with its schedule, oldest entry first, and the
     * current tier, for a game in any status.
     * Sends: getGame(7) for a DRAFT game with tier 2 since 2000 and tier 1 from NOW + 10 days.
     * Expects: title, slug, status "DRAFT", genres ["Puzzle"], currentTier 2, schedule
     * [tier 2 at 2000, tier 1 at NOW + 10 days].
     */
    @Test
    void getGame_returnsTheFullRecordWithScheduleOldestFirst() {
        Game game = storedGame(GameStatus.DRAFT);
        Instant future = NOW.plus(Duration.ofDays(10));
        game.addTierEntry(1, future, NOW);

        AdminGameDetail detail = adminGameService.getGame(GAME_ID);

        assertEquals("Frost Harbor", detail.title());
        assertEquals("frost-harbor", detail.slug());
        assertEquals("DRAFT", detail.status());
        assertEquals(List.of("Puzzle"), detail.genres());
        assertEquals(2, detail.currentTier());
        assertEquals(2, detail.tierSchedule().size());
        assertEquals(SCHEDULE_START, detail.tierSchedule().get(0).effectiveFrom());
        assertEquals(future, detail.tierSchedule().get(1).effectiveFrom());
        assertEquals(1, detail.tierSchedule().get(1).tierRank());
    }

    /**
     * Rule (SPEC-R2 6.6, GET list): every game in every status, newest first (highest id first,
     * the order findAllByOrderByIdDesc returns).
     * Sends: listGames(0, 20) where the repository returns game 8 (DRAFT) then game 7 (PUBLISHED).
     * Expects: two summaries in that order, with their statuses; totalElements 2; page 0; size 20.
     */
    @Test
    void listGames_everyStatus_newestFirst() {
        Game newer = gameWithId(8L, "Newer Game", "newer-game", GameStatus.DRAFT);
        Game older = gameWithId(7L, "Older Game", "older-game", GameStatus.PUBLISHED);
        when(gameRepository.findAllByOrderByIdDesc()).thenReturn(List.of(newer, older));

        AdminGamePageResponse page = adminGameService.listGames(0, 20);

        assertEquals(2, page.totalElements());
        assertEquals(0, page.page());
        assertEquals(20, page.size());
        assertEquals(8L, page.content().get(0).gameId());
        assertEquals("DRAFT", page.content().get(0).status());
        assertEquals(7L, page.content().get(1).gameId());
        assertEquals("PUBLISHED", page.content().get(1).status());
    }

    // ------------------------------------------------------------------ tier schedule

    /**
     * Rule AC-3 (idea.md "Failure cases"): a tier change cannot start in the past.
     * Sends: addTierEntry(admin, 7, tier 1 effective NOW minus 1 second).
     * Expects: RequestRefusedException 400 "A tier change must start in the future"; no audit.
     */
    @Test
    void addTierEntry_inThePast_is400() {
        Game game = storedGame(GameStatus.PUBLISHED);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.addTierEntry(ADMIN, GAME_ID, new TierEntryRequest(1, NOW.minusSeconds(1))));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("A tier change must start in the future", refused.getMessage());
        assertEquals(1, game.getTierSchedule().size(), "no entry added");
        verifyNoAudit();
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 5): a future tier change is added and audited.
     * Sends: addTierEntry(admin, 7, tier 1 effective 2027-01-15T00:00:00Z).
     * Expects: a response with tier 1 at that moment; audit TIER_ENTRY_ADDED (resource TIER_ENTRY).
     */
    @Test
    void addTierEntry_inTheFuture_isAddedAndAudited() {
        storedGame(GameStatus.PUBLISHED);
        Instant future = Instant.parse("2027-01-15T00:00:00Z");

        TierEntryResponse added = adminGameService.addTierEntry(ADMIN, GAME_ID, new TierEntryRequest(1, future));

        assertEquals(1, added.tierRank());
        assertEquals(future, added.effectiveFrom());
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), eq("TIER_ENTRY_ADDED"), eq("TIER_ENTRY"), any(),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-2 (idea.md "Failure cases"): an entry already in effect cannot be changed.
     * Sends: updateTierEntry(admin, 30, tier 1 next month) where entry 30 took effect in 2000.
     * Expects: RequestRefusedException 409 "A tier change that has taken effect cannot be
     * changed"; the entry keeps tier 2 and its moment; no audit.
     */
    @Test
    void updateTierEntry_alreadyInEffect_is409() {
        Game game = storedGame(GameStatus.PUBLISHED);
        TierScheduleEntry effective = storedEntry(game, 30L, SCHEDULE_START);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateTierEntry(ADMIN, 30L,
                        new TierEntryRequest(1, NOW.plus(Duration.ofDays(30)))));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("A tier change that has taken effect cannot be changed", refused.getMessage());
        assertEquals(2, effective.getTierRank());
        assertEquals(SCHEDULE_START, effective.getEffectiveFrom());
        verifyNoAudit();
    }

    /**
     * Rule AC-2: an entry taking effect exactly now has taken effect (not after now).
     * Sends: updateTierEntry(admin, 31, tier 1 next month) where entry 31 is effective at NOW.
     * Expects: RequestRefusedException 409.
     */
    @Test
    void updateTierEntry_effectiveExactlyNow_is409() {
        Game game = storedGame(GameStatus.PUBLISHED);
        storedEntry(game, 31L, NOW);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateTierEntry(ADMIN, 31L,
                        new TierEntryRequest(1, NOW.plus(Duration.ofDays(30)))));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 5): a future entry can be rescheduled.
     * Sends: updateTierEntry(admin, 32, tier 3 at NOW + 20 days) where entry 32 is tier 1 at
     * NOW + 10 days.
     * Expects: the entry is now tier 3 at NOW + 20 days; the response says so; audit
     * TIER_ENTRY_CHANGED (resource TIER_ENTRY).
     */
    @Test
    void updateTierEntry_future_isRescheduledAndAudited() {
        Game game = storedGame(GameStatus.PUBLISHED);
        TierScheduleEntry future = storedEntry(game, 32L, NOW.plus(Duration.ofDays(10)));
        Instant later = NOW.plus(Duration.ofDays(20));

        TierEntryResponse changed = adminGameService.updateTierEntry(ADMIN, 32L, new TierEntryRequest(3, later));

        assertEquals(3, future.getTierRank());
        assertEquals(later, future.getEffectiveFrom());
        assertEquals(3, changed.tierRank());
        assertEquals(later, changed.effectiveFrom());
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), eq("TIER_ENTRY_CHANGED"), eq("TIER_ENTRY"),
                any(), eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule (spec.md contract): a future entry cannot be moved into the past.
     * Sends: updateTierEntry(admin, 33, tier 1 at NOW minus 1 second) where entry 33 is in the future.
     * Expects: RequestRefusedException 400 "A tier change must start in the future".
     */
    @Test
    void updateTierEntry_movedIntoThePast_is400() {
        Game game = storedGame(GameStatus.PUBLISHED);
        storedEntry(game, 33L, NOW.plus(Duration.ofDays(10)));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateTierEntry(ADMIN, 33L, new TierEntryRequest(1, NOW.minusSeconds(1))));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("A tier change must start in the future", refused.getMessage());
    }

    /**
     * Rule (spec.md contract): an unknown entry is 404.
     * Sends: updateTierEntry(admin, 404, ...) where findById(404) is empty.
     * Expects: RequestRefusedException 404 "Tier change not found".
     */
    @Test
    void updateTierEntry_unknown_is404() {
        when(tierScheduleEntryRepository.findById(404L)).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.updateTierEntry(ADMIN, 404L,
                        new TierEntryRequest(1, NOW.plus(Duration.ofDays(30)))));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("Tier change not found", refused.getMessage());
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 5): a future entry can be removed.
     * Sends: deleteTierEntry(admin, 34) where entry 34 is tier 1 at NOW + 10 days.
     * Expects: the entry is gone (removed from the game's schedule or deleted through the
     * repository); audit TIER_ENTRY_DELETED (resource TIER_ENTRY).
     */
    @Test
    void deleteTierEntry_future_isRemovedAndAudited() {
        Game game = storedGame(GameStatus.PUBLISHED);
        TierScheduleEntry future = storedEntry(game, 34L, NOW.plus(Duration.ofDays(10)));

        adminGameService.deleteTierEntry(ADMIN, 34L);

        // Both are needed (run 20 review): left in the game's set, the game's cascade would save the
        // entry again and the delete would not happen.
        assertFalse(game.getTierSchedule().contains(future), "the entry is removed from the game");
        assertTrue(repositoryDeleteWasCalled(), "the entry is deleted through the repository");
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), eq("TIER_ENTRY_DELETED"), eq("TIER_ENTRY"),
                any(), eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-2: an entry already in effect cannot be removed.
     * Sends: deleteTierEntry(admin, 35) where entry 35 took effect in 2000.
     * Expects: RequestRefusedException 409 "A tier change that has taken effect cannot be
     * changed"; the entry is still in the schedule; no repository delete; no audit.
     */
    @Test
    void deleteTierEntry_alreadyInEffect_is409() {
        Game game = storedGame(GameStatus.PUBLISHED);
        TierScheduleEntry effective = storedEntry(game, 35L, SCHEDULE_START);

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.deleteTierEntry(ADMIN, 35L));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("A tier change that has taken effect cannot be changed", refused.getMessage());
        assertTrue(game.getTierSchedule().contains(effective), "the entry is kept");
        assertFalse(repositoryDeleteWasCalled(), "nothing deleted");
        verifyNoAudit();
    }

    /**
     * Rule (spec.md contract): removing an unknown entry is 404.
     * Sends: deleteTierEntry(admin, 404) where findById(404) is empty.
     * Expects: RequestRefusedException 404 "Tier change not found".
     */
    @Test
    void deleteTierEntry_unknown_is404() {
        when(tierScheduleEntryRepository.findById(404L)).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminGameService.deleteTierEntry(ADMIN, 404L));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("Tier change not found", refused.getMessage());
    }

    // ------------------------------------------------------------------ helpers

    /** One captured call to auditService.record. */
    private record AuditCall(String action, Map<String, Object> before, Map<String, Object> after) {
    }

    /**
     * Checks that auditService.record was called exactly once and returns what it was given.
     *
     * @return the action and the before and after maps of that one call
     */
    private AuditCall onlyAudit() {
        ArgumentCaptor<String> action = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), action.capture(), eq("GAME"), eq("7"),
                eq(AuditOutcome.SUCCESS), before.capture(), after.capture());
        assertNotNull(before.getValue(), "before values are recorded");
        assertNotNull(after.getValue(), "after values are recorded");
        return new AuditCall(action.getValue(), before.getValue(), after.getValue());
    }

    /** Checks that no audit row was written. */
    private void verifyNoAudit() {
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /**
     * @param game a game being saved
     * @return the same game, with id 7 if it had none
     */
    private static Game withId(Game game) {
        if (game.getId() == null) {
            ReflectionTestUtils.setField(game, "id", GAME_ID);
        }
        return game;
    }

    /** @return the last game passed to gameRepository.saveAndFlush */
    private Game lastSavedGame() {
        ArgumentCaptor<Game> saved = ArgumentCaptor.forClass(Game.class);
        verify(gameRepository, Mockito.atLeastOnce()).saveAndFlush(saved.capture());
        List<Game> all = saved.getAllValues();
        return all.get(all.size() - 1);
    }

    /**
     * Every tier entry of a new game, whether it was added to the game (saved by cascade) or saved
     * on its own through TierScheduleEntryRepository.
     *
     * @return the distinct entries
     */
    private List<TierScheduleEntry> allEntries(Game game) {
        List<TierScheduleEntry> entries = new ArrayList<>(game.getTierSchedule());
        for (Invocation invocation : Mockito.mockingDetails(tierScheduleEntryRepository).getInvocations()) {
            if (invocation.getMethod().getName().equals("save")
                    && invocation.getArgument(0) instanceof TierScheduleEntry entry
                    && !entries.contains(entry)) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /** @return true when any delete method of TierScheduleEntryRepository was called */
    private boolean repositoryDeleteWasCalled() {
        Collection<Invocation> invocations = Mockito.mockingDetails(tierScheduleEntryRepository).getInvocations();
        for (Invocation invocation : invocations) {
            if (invocation.getMethod().getName().startsWith("delete")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The example request of idea.md: Frost Harbor, genre Puzzle, regions US and EU, licensed a
     * year either side of NOW.
     *
     * @param title       the title to send
     * @param initialTier the initial tier (null to leave it out, as an update does)
     */
    private static AdminGameRequest frostHarbor(String title, Integer initialTier) {
        return request(title, "frost-harbor", List.of("Puzzle"), LICENSE_START, LICENSE_END, initialTier);
    }

    /** @return a request with the example game's other fields and the given ones */
    private static AdminGameRequest request(String title, String slug, List<String> genres, Instant licenseStart,
                                            Instant licenseEnd, Integer initialTier) {
        return new AdminGameRequest(title, slug, "A quiet puzzle.", "A quiet puzzle in a frozen port.",
                "Northwind", "Northwind Studio", LocalDate.of(2026, 11, 1), "https://placehold.co/400x225",
                genres, List.of("US", "EU"), licenseStart, licenseEnd, initialTier);
    }

    /**
     * Puts the example game (id 7, exactly the fields of {@link #frostHarbor}, tier 2 since 2000)
     * into the fake database with the given status.
     *
     * @return the stored game
     */
    private Game storedGame(GameStatus status) {
        Game game = new Game("Frost Harbor", "frost-harbor", "A quiet puzzle.", "A quiet puzzle in a frozen port.",
                "Northwind", "Northwind Studio", LocalDate.of(2026, 11, 1), "https://placehold.co/400x225",
                status, LICENSE_START, LICENSE_END, new HashSet<>(Set.of(puzzle)),
                new HashSet<>(Set.of("US", "EU")));
        ReflectionTestUtils.setField(game, "id", GAME_ID);
        game.addTierEntry(2, SCHEDULE_START, SCHEDULE_START);
        when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(game));
        return game;
    }

    /** @return a game with the given id, title, slug and status, tier 1 since 2000 */
    private Game gameWithId(Long id, String title, String slug, GameStatus status) {
        Game game = new Game(title, slug, "Short.", "Long.", "Publisher", "Developer", LocalDate.of(2026, 1, 1),
                "https://placehold.co/400x225", status, LICENSE_START, LICENSE_END, new HashSet<>(),
                new HashSet<>(Set.of("US")));
        ReflectionTestUtils.setField(game, "id", id);
        game.addTierEntry(1, SCHEDULE_START, SCHEDULE_START);
        return game;
    }

    /**
     * Adds a tier-1 entry (tier 2 when it is the 2000 one) to the game and puts it into the fake
     * database under the given id. An entry at SCHEDULE_START reuses the game's existing one.
     *
     * @return the stored entry
     */
    private TierScheduleEntry storedEntry(Game game, Long entryId, Instant effectiveFrom) {
        TierScheduleEntry entry = null;
        for (TierScheduleEntry existing : game.getTierSchedule()) {
            if (existing.getEffectiveFrom().equals(effectiveFrom)) {
                entry = existing;
            }
        }
        if (entry == null) {
            game.addTierEntry(1, effectiveFrom, NOW.minus(Duration.ofDays(1)));
            for (TierScheduleEntry existing : game.getTierSchedule()) {
                if (existing.getEffectiveFrom().equals(effectiveFrom)) {
                    entry = existing;
                }
            }
        }
        ReflectionTestUtils.setField(entry, "id", entryId);
        when(tierScheduleEntryRepository.findById(entryId)).thenReturn(Optional.of(entry));
        return entry;
    }
}
