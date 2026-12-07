package com.gameflix.catalog;

import com.gameflix.catalog.dto.UpcomingTierChange;
import com.gameflix.catalog.dto.AccessRulesResponse;
import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.GamePageResponse;
import com.gameflix.catalog.dto.GameSearchParams;
import com.gameflix.catalog.dto.GameSummaryResponse;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The catalog's rules: which games are visible, which are leaving soon, how search filters
 * apply, and what tier a game needs.
 *
 * <p>Where it sits: {@link GameController} → <b>GameService</b> → {@link GameRepository} /
 * {@link GenreRepository} → database. It turns {@link Game} entities into response records, so
 * no entity ever leaves this class.
 *
 * <p>Satisfies docs/SPEC.md section 6 ("GameService rules": visible, leaving soon, search) and
 * section 11, rule E-2 (only this class reads the tier schedule; everything else asks
 * {@link #currentTierRank}). M-03.
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class GameService {

    // "Leaving soon" means the license ends within this many days (docs/SPEC.md section 6).
    private static final Duration LEAVING_SOON_WINDOW = Duration.ofDays(14);

    // Defaults for the optional paging parameters (docs/SPEC.md section 6).
    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 12;

    private final GameRepository gameRepository;
    private final GenreRepository genreRepository;
    private final Clock clock;

    /**
     * @param gameRepository  reads games
     * @param genreRepository reads genres
     * @param clock           tells the time; tests pass a fixed clock so "now" never moves
     */
    public GameService(GameRepository gameRepository, GenreRepository genreRepository, Clock clock) {
        this.gameRepository = gameRepository;
        this.genreRepository = genreRepository;
        this.clock = clock;
    }

    /**
     * Searches the visible games, newest release first, and returns one page.
     *
     * @param params the validated query parameters; any of them may be null
     * @return the requested page and the totals
     */
    public GamePageResponse searchGames(GameSearchParams params) {
        // Read the clock once, so every game is judged against the same moment.
        Instant now = clock.instant();

        // Fill in the paging defaults for parameters that were not sent.
        int page = DEFAULT_PAGE;
        if (params.page() != null) {
            page = params.page();
        }
        int size = DEFAULT_SIZE;
        if (params.size() != null) {
            size = params.size();
        }

        // Keep only the visible games that pass every filter. The repository already returns
        // them newest first, and keeping them in order here keeps that order.
        List<Game> matches = new ArrayList<>();
        for (Game game : gameRepository.findAllByOrderByReleaseDateDescIdAsc()) {
            if (isVisible(game, now) && matchesFilters(game, params, now)) {
                matches.add(game);
            }
        }

        // Cut out the requested page. Math.min keeps both ends inside the list, so a page past
        // the end is simply empty instead of an error.
        int fromIndex = Math.min(page * size, matches.size());
        int toIndex = Math.min(fromIndex + size, matches.size());
        List<GameSummaryResponse> content = new ArrayList<>();
        for (Game game : matches.subList(fromIndex, toIndex)) {
            content.add(toSummary(game, now));
        }

        // Round up: 13 games at 12 per page is 2 pages.
        int totalPages = (matches.size() + size - 1) / size;

        return new GamePageResponse(content, page, size, matches.size(), totalPages);
    }

    /**
     * Returns one game for the public detail page, if it is visible.
     *
     * @param gameId the game's id
     * @return the full description
     * @throws GameNotFoundException if no game has this id, or the game is not visible (→ 404)
     */
    public GameDetailResponse getVisibleGame(Long gameId) {
        Instant now = clock.instant();
        Game game = findGame(gameId);

        // A hidden game answers exactly like a missing one, so the public cannot discover drafts
        // or games whose license has not started.
        if (!isVisible(game, now)) {
            throw new GameNotFoundException();
        }

        return new GameDetailResponse(
                game.getId(),
                game.getTitle(),
                game.getShortDescription(),
                game.getCoverImage(),
                genreNames(game),
                currentTierRank(game, now),
                isLeavingSoon(game, now),
                game.getLongDescription(),
                game.getPublisher(),
                game.getDeveloper(),
                game.getReleaseDate(),
                sortedRegions(game),
                upcomingTierChange(game, now));
    }

    /**
     * Returns the access rules of a PUBLISHED game, whether or not it is inside its licensing
     * window. The Subscription Service makes the access decision from them (M-05): a PUBLISHED
     * game outside its window still gets its rules, so Subscription can answer LICENSE_EXPIRED.
     *
     * @param gameId the game's id
     * @return tier, licensing window and permitted regions
     * @throws GameNotFoundException if no game has this id, or the game is not PUBLISHED (→ 404)
     */
    public AccessRulesResponse getAccessRules(Long gameId) {
        Instant now = clock.instant();
        Game game = findGame(gameId);

        // SECURITY: a DRAFT or ARCHIVED game has no access rules, so it can never be played,
        // even by someone who knows its id (D-63, replacing D-41's open question). It answers
        // exactly like a missing game.
        if (game.getStatus() != GameStatus.PUBLISHED) {
            throw new GameNotFoundException();
        }
        // No tier in effect yet: the game cannot be played, so it has no rules (SPEC-R2 6.1).
        Integer tierRank = currentTierRank(game, now);
        if (tierRank == null) {
            throw new GameNotFoundException();
        }
        return new AccessRulesResponse(
                game.getId(),
                game.getTitle(),
                tierRank,
                game.getLicenseStart(),
                game.getLicenseEnd(),
                sortedRegions(game));
    }

    /**
     * All genre names for the catalog's genre filter.
     *
     * @return every genre name, A to Z
     */
    public List<String> listGenreNames() {
        List<String> names = new ArrayList<>();
        for (Genre genre : genreRepository.findAllByOrderByNameAsc()) {
            names.add(genre.getName());
        }
        return names;
    }

    /**
     * The tier a game needs at a given moment: the schedule entry with the latest
     * {@code effectiveFrom} that is not after {@code now} (docs/SPEC-R2.md section 6.1). Rule E-2:
     * every other piece of code asks this method instead of reading the schedule.
     *
     * @param game the game
     * @param now  the moment to ask about
     * @return 1, 2 or 3; null when no entry is in effect yet (the game is then not visible)
     */
    public Integer currentTierRank(Game game, Instant now) {
        TierScheduleEntry inEffect = null;
        for (TierScheduleEntry entry : game.getTierSchedule()) {
            // Skip entries that start later than now.
            if (entry.getEffectiveFrom().isAfter(now)) {
                continue;
            }
            // Keep the one that started most recently (ties: see newerSameMoment).
            if (inEffect == null || entry.getEffectiveFrom().isAfter(inEffect.getEffectiveFrom())
                    || newerSameMoment(entry, inEffect)) {
                inEffect = entry;
            }
        }
        if (inEffect == null) {
            return null;
        }
        return inEffect.getTierRank();
    }

    /**
     * The next scheduled tier change: the entry with the earliest {@code effectiveFrom} after
     * {@code now} (docs/SPEC-R2.md section 6.1).
     *
     * @param game the game
     * @param now  the current moment
     * @return the change, or null when nothing is scheduled
     */
    public UpcomingTierChange upcomingTierChange(Game game, Instant now) {
        TierScheduleEntry next = null;
        for (TierScheduleEntry entry : game.getTierSchedule()) {
            // Only entries that start later than now.
            if (!entry.getEffectiveFrom().isAfter(now)) {
                continue;
            }
            // Keep the one that starts soonest (ties: see newerSameMoment).
            if (next == null || entry.getEffectiveFrom().isBefore(next.getEffectiveFrom())
                    || newerSameMoment(entry, next)) {
                next = entry;
            }
        }
        if (next == null) {
            return null;
        }
        return new UpcomingTierChange(next.getTierRank(), next.getEffectiveFrom());
    }

    /**
     * Breaks a tie between two entries that take effect at the same moment: the one made later
     * wins (later {@code createdAt}, then the higher id), so the answer is the same on every
     * request (run 11 review; the database does not forbid such ties).
     *
     * @param candidate an entry
     * @param current   the entry chosen so far
     * @return true when both start together and {@code candidate} is the newer one
     */
    private boolean newerSameMoment(TierScheduleEntry candidate, TierScheduleEntry current) {
        if (!candidate.getEffectiveFrom().equals(current.getEffectiveFrom())) {
            return false;
        }
        if (!candidate.getCreatedAt().equals(current.getCreatedAt())) {
            return candidate.getCreatedAt().isAfter(current.getCreatedAt());
        }
        // Same moment and same creation time: the higher id (saved later) wins.
        return candidate.getId() != null && current.getId() != null && candidate.getId() > current.getId();
    }

    /**
     * Rule 1, "visible": the game is PUBLISHED, {@code licenseStart <= now < licenseEnd}, and a
     * tier is in effect (docs/SPEC-R2.md section 6.1).
     *
     * @param game the game
     * @param now  the current moment
     * @return true if the public may see the game
     */
    boolean isVisible(Game game, Instant now) {
        if (game.getStatus() != GameStatus.PUBLISHED) {
            return false;
        }
        // "not before the start" is the same as start <= now.
        boolean started = !now.isBefore(game.getLicenseStart());
        // The end itself is excluded: at exactly licenseEnd the game is gone.
        boolean notEnded = now.isBefore(game.getLicenseEnd());
        // A game with no tier in effect yet cannot be offered on any plan (SPEC-R2 6.1).
        boolean hasTier = currentTierRank(game, now) != null;
        return started && notEnded && hasTier;
    }

    /**
     * Rule 2, "leaving soon": the game is visible and its license ends within the next 14 days.
     *
     * @param game the game
     * @param now  the current moment
     * @return true if the catalog should show a "Leaving soon" badge
     */
    boolean isLeavingSoon(Game game, Instant now) {
        if (!isVisible(game, now)) {
            return false;
        }
        Instant windowEnd = now.plus(LEAVING_SOON_WINDOW);
        // "not after the window's end" is the same as licenseEnd <= now + 14 days.
        return !game.getLicenseEnd().isAfter(windowEnd);
    }

    /**
     * Rule 3, "search": checks the optional filters. A null or blank filter means "no filter".
     *
     * @param game   a visible game
     * @param params the search parameters
     * @param now    the current moment (for the tier, rule E-2)
     * @return true if the game passes every filter that was sent
     */
    private boolean matchesFilters(Game game, GameSearchParams params, Instant now) {
        // Title contains q, ignoring letter case. Locale.ROOT lower-cases the same way everywhere.
        String q = params.q();
        if (q != null && !q.isBlank()) {
            String title = game.getTitle().toLowerCase(Locale.ROOT);
            String wanted = q.trim().toLowerCase(Locale.ROOT);
            if (!title.contains(wanted)) {
                return false;
            }
        }

        // The game has a genre with this name, ignoring letter case.
        String genre = params.genre();
        if (genre != null && !genre.isBlank()) {
            boolean hasGenre = false;
            for (Genre gameGenre : game.getGenres()) {
                if (gameGenre.getName().equalsIgnoreCase(genre.trim())) {
                    hasGenre = true;
                }
            }
            if (!hasGenre) {
                return false;
            }
        }

        // The game is available at this tier: it needs this tier or a lower one, so tier=2 shows
        // tier 1 and tier 2 games (D-64, replacing D-35).
        if (params.tier() != null && currentTierRank(game, now) > params.tier()) {
            return false;
        }

        // The game may be played in this region.
        String region = params.region();
        if (region != null && !game.getPermittedRegions().contains(region)) {
            return false;
        }

        return true;
    }

    /**
     * Loads a game by id, visible or not.
     *
     * @param gameId the game's id
     * @return the game
     * @throws GameNotFoundException if no game has this id
     */
    private Game findGame(Long gameId) {
        Optional<Game> foundGame = gameRepository.findById(gameId);
        if (foundGame.isEmpty()) {
            throw new GameNotFoundException();
        }
        return foundGame.get();
    }

    /**
     * Copies a game into the summary record used by the catalog grid.
     *
     * @param game the game
     * @param now  the current moment
     * @return the summary
     */
    private GameSummaryResponse toSummary(Game game, Instant now) {
        return new GameSummaryResponse(
                game.getId(),
                game.getTitle(),
                game.getShortDescription(),
                game.getCoverImage(),
                genreNames(game),
                currentTierRank(game, now),
                isLeavingSoon(game, now));
    }

    /**
     * @param game the game
     * @return its genre names, A to Z (a Set has no order, so sort for a stable response)
     */
    private List<String> genreNames(Game game) {
        List<String> names = new ArrayList<>();
        for (Genre genre : game.getGenres()) {
            names.add(genre.getName());
        }
        Collections.sort(names);
        return names;
    }

    /**
     * @param game the game
     * @return its permitted region codes, A to Z
     */
    private List<String> sortedRegions(Game game) {
        List<String> regions = new ArrayList<>(game.getPermittedRegions());
        Collections.sort(regions);
        return regions;
    }
}
