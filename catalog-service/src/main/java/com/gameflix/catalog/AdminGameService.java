package com.gameflix.catalog;

import com.gameflix.catalog.dto.AdminGameDetail;
import com.gameflix.catalog.dto.AdminGamePageResponse;
import com.gameflix.catalog.dto.AdminGameRequest;
import com.gameflix.catalog.dto.AdminGameSummary;
import com.gameflix.catalog.dto.TierEntryRequest;
import com.gameflix.catalog.dto.TierEntryResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The administrator's catalog management: list, create, edit, publish, archive and delist games,
 * and edit future tier-schedule entries. Every change is written to the audit log with before and
 * after values.
 *
 * <p>Where it sits: {@link AdminGameController} (ADMIN only, rule E-7) → <b>AdminGameService</b>
 * → {@link GameRepository}, {@link TierScheduleEntryRepository}; {@link GameService} answers the
 * current tier and visibility (rule E-2); {@link AuditService} records every change.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 3.2 and 6.6 (REQ-ADM-002, 003, 007 to 016).
 */
// @Service: Spring creates one shared instance and injects it where needed.
@Service
public class AdminGameService {

    private final GameRepository gameRepository;
    private final GenreRepository genreRepository;
    private final TierScheduleEntryRepository tierScheduleEntryRepository;
    private final GameService gameService;
    private final AuditService auditService;
    private final Clock clock;

    /**
     * @param gameRepository              stores games
     * @param genreRepository             finds genres by name
     * @param tierScheduleEntryRepository stores single tier-schedule entries
     * @param gameService                 the catalog rules (current tier)
     * @param auditService                records every change
     * @param clock                       the time source
     */
    public AdminGameService(GameRepository gameRepository, GenreRepository genreRepository,
                            TierScheduleEntryRepository tierScheduleEntryRepository, GameService gameService,
                            AuditService auditService, Clock clock) {
        this.gameRepository = gameRepository;
        this.genreRepository = genreRepository;
        this.tierScheduleEntryRepository = tierScheduleEntryRepository;
        this.gameService = gameService;
        this.auditService = auditService;
        this.clock = clock;
    }

    /**
     * Every game in every status, newest first (docs/SPEC-R2.md section 6.6).
     *
     * @param page the page, from 0
     * @param size games per page
     * @return the page
     */
    public AdminGamePageResponse listGames(int page, int size) {
        Instant now = clock.instant();
        List<Game> all = gameRepository.findAllByOrderByIdDesc();
        // long arithmetic: a huge page number must give an empty page, not an overflow (run 20 review).
        int fromIndex = (int) Math.min((long) page * size, all.size());
        int toIndex = Math.min(fromIndex + size, all.size());
        List<AdminGameSummary> content = new ArrayList<>();
        for (Game game : all.subList(fromIndex, toIndex)) {
            content.add(new AdminGameSummary(game.getId(), game.getTitle(), game.getSlug(), game.getStatus().name(),
                    game.getLicenseStart(), game.getLicenseEnd(), gameService.currentTierRank(game, now)));
        }
        int totalPages = (all.size() + size - 1) / size;
        return new AdminGamePageResponse(content, page, size, all.size(), totalPages);
    }

    /**
     * @param gameId the game
     * @return its full record with the tier schedule
     * @throws GameNotFoundException if there is no such game (→ 404)
     */
    public AdminGameDetail getGame(Long gameId) {
        return toDetail(findGame(gameId));
    }

    /**
     * Creates a game as DRAFT with its first tier-schedule entry in effect from now
     * (docs/SPEC-R2.md section 6.6; REQ-ADM-007).
     *
     * @param admin   the administrator
     * @param request the game's fields, with {@code initialTier}
     * @return the new game
     * @throws RequestRefusedException 400 (no initial tier, license order, unknown genre); 409 (slug)
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public AdminGameDetail createGame(CurrentUser admin, AdminGameRequest request) {
        Instant now = clock.instant();
        if (request.initialTier() == null) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "Choose an initial tier");
        }
        requireLicenseOrder(request);
        Set<Genre> genres = findGenres(request.genres());
        if (gameRepository.existsBySlug(request.slug())) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "That slug is already in use");
        }

        Game game = new Game(request.title(), request.slug(), request.shortDescription(), request.longDescription(),
                request.publisher(), request.developer(), request.releaseDate(), request.coverImage(),
                GameStatus.DRAFT, request.licenseStart(), request.licenseEnd(), genres,
                new HashSet<>(request.permittedRegions()));
        // The first tier entry is in effect from this moment.
        game.addTierEntry(request.initialTier(), now, now);
        Game saved = saveCheckingSlug(game);

        Map<String, Object> after = fields(saved);
        after.put("status", GameStatus.DRAFT.name());
        after.put("initialTier", request.initialTier());
        auditService.record(actor(admin), "GAME_CREATED", "GAME", String.valueOf(saved.getId()),
                AuditOutcome.SUCCESS, null, after);
        return toDetail(saved);
    }

    /**
     * Edits a game's details (docs/SPEC-R2.md section 6.6; REQ-ADM-008). The audit row holds only
     * the fields that changed, before and after; nothing changed means no row.
     *
     * @param admin   the administrator
     * @param gameId  the game
     * @param request the new fields ({@code initialTier} is ignored)
     * @return the game afterwards
     * @throws RequestRefusedException 400 (license order, unknown genre); 409 (slug of another game)
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public AdminGameDetail updateGame(CurrentUser admin, Long gameId, AdminGameRequest request) {
        Game game = findGame(gameId);
        requireLicenseOrder(request);
        Set<Genre> genres = findGenres(request.genres());
        if (gameRepository.existsBySlugAndIdNot(request.slug(), gameId)) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "That slug is already in use");
        }

        Map<String, Object> oldFields = fields(game);
        game.updateDetails(request.title(), request.slug(), request.shortDescription(), request.longDescription(),
                request.publisher(), request.developer(), request.releaseDate(), request.coverImage(), genres,
                new HashSet<>(request.permittedRegions()), request.licenseStart(), request.licenseEnd());
        Map<String, Object> newFields = fields(game);
        Game saved = saveCheckingSlug(game);

        // Keep only what changed (docs/SPEC-R2.md section 3.2: "only the changed fields").
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        for (Map.Entry<String, Object> field : newFields.entrySet()) {
            Object oldValue = oldFields.get(field.getKey());
            if (!field.getValue().equals(oldValue)) {
                before.put(field.getKey(), oldValue);
                after.put(field.getKey(), field.getValue());
            }
        }
        if (!after.isEmpty()) {
            auditService.record(actor(admin), "GAME_UPDATED", "GAME", String.valueOf(gameId),
                    AuditOutcome.SUCCESS, before, after);
        }
        return toDetail(saved);
    }

    /**
     * Publishes, archives or returns a game to draft (docs/SPEC-R2.md section 6.6; REQ-ADM-009, 011).
     *
     * @param admin  the administrator
     * @param gameId the game
     * @param status the new status
     * @return the game afterwards
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public AdminGameDetail changeStatus(CurrentUser admin, Long gameId, GameStatus status) {
        Game game = findGame(gameId);
        String oldStatus = game.getStatus().name();
        game.changeStatus(status);
        Game saved = gameRepository.save(game);
        auditService.record(actor(admin), "GAME_STATUS_CHANGED", "GAME", String.valueOf(gameId),
                AuditOutcome.SUCCESS, Map.of("status", oldStatus), Map.of("status", status.name()));
        return toDetail(saved);
    }

    /**
     * Delists a game: its license ends now, so it leaves the catalog and new plays are refused
     * with LICENSE_EXPIRED (docs/SPEC-R2.md section 6.6; REQ-ADM-010).
     *
     * @param admin  the administrator
     * @param gameId the game
     * @return the game afterwards
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public AdminGameDetail delist(CurrentUser admin, Long gameId) {
        Instant now = clock.instant();
        Game game = findGame(gameId);
        // A license that has not started cannot end now: its end would come before its start, and
        // the game is not in the catalog yet anyway (run 20 review).
        if (game.getLicenseStart().isAfter(now)) {
            throw new RequestRefusedException(HttpStatus.CONFLICT,
                    "This game's license has not started yet. Archive the game instead.");
        }
        Instant oldEnd = game.getLicenseEnd();
        game.delist(now);
        Game saved = gameRepository.save(game);
        auditService.record(actor(admin), "GAME_DELISTED", "GAME", String.valueOf(gameId),
                AuditOutcome.SUCCESS, Map.of("licenseEnd", oldEnd), Map.of("licenseEnd", now));
        return toDetail(saved);
    }

    /**
     * Schedules a tier change for the future (docs/SPEC-R2.md section 6.6; REQ-ADM-013 to 016).
     *
     * @param admin   the administrator
     * @param gameId  the game
     * @param request tier and moment
     * @return the new entry
     * @throws RequestRefusedException 400 "A tier change must start in the future"
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public TierEntryResponse addTierEntry(CurrentUser admin, Long gameId, TierEntryRequest request) {
        Instant now = clock.instant();
        Game game = findGame(gameId);
        requireFuture(request.effectiveFrom(), now);
        TierScheduleEntry saved = tierScheduleEntryRepository.save(
                new TierScheduleEntry(game, request.tierRank(), request.effectiveFrom(), now));
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("gameId", gameId);
        after.put("tierRank", request.tierRank());
        after.put("effectiveFrom", request.effectiveFrom());
        auditService.record(actor(admin), "TIER_ENTRY_ADDED", "TIER_ENTRY", String.valueOf(saved.getId()),
                AuditOutcome.SUCCESS, null, after);
        return toEntryResponse(saved);
    }

    /**
     * Changes a tier-schedule entry that has not taken effect yet.
     *
     * @param admin   the administrator
     * @param entryId the entry
     * @param request the new tier and moment (also in the future)
     * @return the entry afterwards
     * @throws RequestRefusedException 404 unknown; 409 already in effect; 400 new moment not in the future
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public TierEntryResponse updateTierEntry(CurrentUser admin, Long entryId, TierEntryRequest request) {
        Instant now = clock.instant();
        TierScheduleEntry entry = findChangeableEntry(entryId, now);
        requireFuture(request.effectiveFrom(), now);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("tierRank", entry.getTierRank());
        before.put("effectiveFrom", entry.getEffectiveFrom());
        entry.reschedule(request.tierRank(), request.effectiveFrom());
        TierScheduleEntry saved = tierScheduleEntryRepository.save(entry);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("tierRank", request.tierRank());
        after.put("effectiveFrom", request.effectiveFrom());
        auditService.record(actor(admin), "TIER_ENTRY_CHANGED", "TIER_ENTRY", String.valueOf(entryId),
                AuditOutcome.SUCCESS, before, after);
        return toEntryResponse(saved);
    }

    /**
     * Removes a tier-schedule entry that has not taken effect yet.
     *
     * @param admin   the administrator
     * @param entryId the entry
     * @throws RequestRefusedException 404 unknown; 409 already in effect
     */
    // @Transactional: the change and its audit row are saved together, or neither is (run 20 review).
    @Transactional
    public void deleteTierEntry(CurrentUser admin, Long entryId) {
        Instant now = clock.instant();
        TierScheduleEntry entry = findChangeableEntry(entryId, now);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("gameId", entry.getGame().getId());
        before.put("tierRank", entry.getTierRank());
        before.put("effectiveFrom", entry.getEffectiveFrom());
        // Inside this one transaction the entry and its game are the same objects Hibernate manages:
        // take the entry out of the game's set first, otherwise the game's cascade would save it
        // again and the delete would silently not happen (run 20 review).
        entry.getGame().removeTierEntry(entry);
        tierScheduleEntryRepository.delete(entry);
        auditService.record(actor(admin), "TIER_ENTRY_DELETED", "TIER_ENTRY", String.valueOf(entryId),
                AuditOutcome.SUCCESS, before, null);
    }

    /**
     * Saves a game now (not at the end of the transaction) so that a slug taken by a request that
     * ran at the same moment is reported as 409, not as a server error (run 20 review). The
     * database's unique index on the slug is the final judge.
     *
     * @param game the game to save
     * @return the saved game
     * @throws RequestRefusedException 409 "That slug is already in use"
     */
    private Game saveCheckingSlug(Game game) {
        try {
            return gameRepository.saveAndFlush(game);
        } catch (DataIntegrityViolationException slugTaken) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "That slug is already in use");
        }
    }

    /**
     * @param entryId an entry's id
     * @param now     the current moment
     * @return the entry, if it exists and has not taken effect
     */
    private TierScheduleEntry findChangeableEntry(Long entryId, Instant now) {
        Optional<TierScheduleEntry> found = tierScheduleEntryRepository.findById(entryId);
        if (found.isEmpty()) {
            throw new RequestRefusedException(HttpStatus.NOT_FOUND, "Tier change not found");
        }
        // The past is fixed: an entry in effect (start not after now) is part of what users had.
        if (!found.get().getEffectiveFrom().isAfter(now)) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "A tier change that has taken effect cannot be changed");
        }
        return found.get();
    }

    /**
     * @param effectiveFrom the requested moment
     * @param now           the current moment
     */
    private static void requireFuture(Instant effectiveFrom, Instant now) {
        if (!effectiveFrom.isAfter(now)) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "A tier change must start in the future");
        }
    }

    /**
     * @param request the game's fields
     */
    private static void requireLicenseOrder(AdminGameRequest request) {
        if (!request.licenseEnd().isAfter(request.licenseStart())) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "The license must end after it starts");
        }
    }

    /**
     * @param names genre names from the request
     * @return the genres; every name must exist
     */
    private Set<Genre> findGenres(List<String> names) {
        List<Genre> found = genreRepository.findByNameIn(names);
        // Fewer found than asked for (ignoring repeated names) means an unknown genre.
        if (found.size() < new HashSet<>(names).size()) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "Unknown genre");
        }
        return new HashSet<>(found);
    }

    /**
     * @param gameId a game's id
     * @return the game
     */
    private Game findGame(Long gameId) {
        Optional<Game> found = gameRepository.findById(gameId);
        if (found.isEmpty()) {
            throw new GameNotFoundException();
        }
        return found.get();
    }

    /**
     * The editable fields as plain values (strings, dates, sorted lists), so two versions can be
     * compared for the audit log.
     *
     * @param game a game
     * @return field name → value, in a fixed order
     */
    private Map<String, Object> fields(Game game) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("title", game.getTitle());
        fields.put("slug", game.getSlug());
        fields.put("shortDescription", game.getShortDescription());
        fields.put("longDescription", game.getLongDescription());
        fields.put("publisher", game.getPublisher());
        fields.put("developer", game.getDeveloper());
        fields.put("releaseDate", game.getReleaseDate().toString());
        fields.put("coverImage", game.getCoverImage());
        fields.put("genres", gameService.genreNames(game));
        fields.put("permittedRegions", sortedRegions(game));
        fields.put("licenseStart", game.getLicenseStart().toString());
        fields.put("licenseEnd", game.getLicenseEnd().toString());
        return fields;
    }

    /**
     * @param game a game
     * @return its full record, with the schedule oldest first
     */
    private AdminGameDetail toDetail(Game game) {
        Instant now = clock.instant();
        List<TierScheduleEntry> entries = new ArrayList<>(game.getTierSchedule());
        entries.sort(Comparator.comparing(TierScheduleEntry::getEffectiveFrom));
        List<TierEntryResponse> schedule = new ArrayList<>();
        for (TierScheduleEntry entry : entries) {
            schedule.add(toEntryResponse(entry));
        }
        return new AdminGameDetail(game.getId(), game.getTitle(), game.getSlug(), game.getShortDescription(),
                game.getLongDescription(), game.getPublisher(), game.getDeveloper(), game.getReleaseDate(),
                game.getCoverImage(), gameService.genreNames(game), sortedRegions(game), game.getLicenseStart(),
                game.getLicenseEnd(), game.getStatus().name(), gameService.currentTierRank(game, now), schedule);
    }

    /**
     * @param entry an entry
     * @return its API form
     */
    private static TierEntryResponse toEntryResponse(TierScheduleEntry entry) {
        return new TierEntryResponse(entry.getId(), entry.getTierRank(), entry.getEffectiveFrom());
    }

    /**
     * @param game a game
     * @return its region codes, A to Z
     */
    private static List<String> sortedRegions(Game game) {
        List<String> regions = new ArrayList<>(game.getPermittedRegions());
        regions.sort(Comparator.naturalOrder());
        return regions;
    }

    /**
     * @param admin the administrator
     * @return the audit actor
     */
    private static AuditActor actor(CurrentUser admin) {
        return new AuditActor(admin.userId(), admin.role());
    }
}
