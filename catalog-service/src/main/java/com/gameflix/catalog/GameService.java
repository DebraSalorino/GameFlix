package com.gameflix.catalog;

import com.gameflix.catalog.dto.UpcomingTierChange;
import com.gameflix.catalog.dto.AccessRulesResponse;
import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.GamePageResponse;
import com.gameflix.catalog.dto.GameSearchParams;
import com.gameflix.catalog.dto.GameSummaryResponse;
import com.gameflix.catalog.dto.GameRowsResponse;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    // How many games each home-page row holds (run 31); GameController uses it for "popular".
    static final int ROW_SIZE = 12;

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
     * Searches the visible games and returns one page: without a search text newest release
     * first; with one, best match first (then newest release), docs/SPEC-R2.md section 6.4.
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

        // Keep only the visible games that pass every filter (genre, tier, region). The
        // repository returns them newest first, and keeping them in order here keeps that order.
        List<Game> matches = new ArrayList<>();
        for (Game game : gameRepository.findAllByOrderByReleaseDateDescIdAsc()) {
            if (isVisible(game, now) && matchesFilters(game, params, now)) {
                matches.add(game);
            }
        }

        // With a search text, score every remaining game, drop the ones that do not match at all,
        // and put the best matches first (docs/SPEC-R2.md section 6.4). Without one, the order
        // stays newest release first (REQ-CAT-017).
        String q = params.q();
        if (q != null && !q.isBlank()) {
            Map<Game, Integer> scores = new HashMap<>();
            List<Game> scored = new ArrayList<>();
            for (Game game : matches) {
                int score = searchScore(game.getTitle(), q);
                if (score > 0) {
                    scores.put(game, score);
                    scored.add(game);
                }
            }
            // Highest score first. List.sort keeps the existing order (newest release, then id)
            // among games with the same score.
            scored.sort((first, second) -> Integer.compare(scores.get(second), scores.get(first)));
            matches = scored;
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
                upcomingTierChange(game, now),
                leavingOn(game, now));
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
     * Rule 3, "filters": checks the optional genre, tier and region filters. A null or blank
     * filter means "no filter". The search text is scored separately ({@link #searchScore}).
     *
     * @param game   a visible game
     * @param params the search parameters
     * @param now    the current moment (for the tier, rule E-2)
     * @return true if the game passes every filter that was sent
     */
    private boolean matchesFilters(Game game, GameSearchParams params, Instant now) {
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
     * How well a title matches a search text (docs/SPEC-R2.md section 6.4; REQ-CAT-015, 016):
     * 4 the title starts with the whole query, 3 it contains it; otherwise each query word must
     * match some title word, by its start (2) or within its allowed typo distance (1), and the
     * score is the lowest level any word needed (D-113); 0 when some word matches nothing.
     * Example for "Ember Wastes Run": "ember" 4, "wastes" 3, "was ru" 2, "embr" 1, "embr was" 1,
     * "xyz" 0.
     *
     * @param title a game's title
     * @param query the search text
     * @return 0 to 4
     */
    int searchScore(String title, String query) {
        // Compare in lower case. Locale.ROOT lower-cases the same way on every computer.
        String lowerTitle = title.toLowerCase(Locale.ROOT);
        String lowerQuery = query.trim().toLowerCase(Locale.ROOT);
        List<String> queryWords = words(lowerQuery);
        if (queryWords.isEmpty()) {
            return 0;
        }

        // 4 and 3: the whole query as typed.
        if (lowerTitle.startsWith(lowerQuery)) {
            return 4;
        }
        if (lowerTitle.contains(lowerQuery)) {
            return 3;
        }

        // 2 and 1, word by word (D-113): each query word finds its own best level in the title, 2 if
        // it is the start of some title word ("was" → "wastes"), else 1 if it is close enough to
        // one ("embr" → "ember"), else 0. A game matches only when every word matched something,
        // and it scores the lowest level any word needed ("embr was" → 1).
        List<String> titleWords = words(lowerTitle);
        int score = 2;
        for (String queryWord : queryWords) {
            int level = wordLevel(queryWord, titleWords);
            if (level == 0) {
                return 0;
            }
            if (level < score) {
                score = level;
            }
        }
        return score;
    }

    /**
     * The best level one query word reaches in a title (docs/SPEC-R2.md section 6.4, D-113): 2 when
     * it is the start of some title word, 1 when it is within its allowed typo distance of some
     * title word, 0 when neither.
     *
     * @param queryWord  one lower-case word of the search text
     * @param titleWords the title's lower-case words
     * @return 2, 1 or 0
     */
    private static int wordLevel(String queryWord, List<String> titleWords) {
        // A word start is the better match, so look for one first.
        for (String titleWord : titleWords) {
            if (titleWord.startsWith(queryWord)) {
                return 2;
            }
        }

        // Otherwise accept a small typo, allowed by the word's length.
        int allowed = allowedTypos(queryWord);
        for (String titleWord : titleWords) {
            if (editDistance(queryWord, titleWord) <= allowed) {
                return 1;
            }
        }
        return 0;
    }

    /**
     * Splits text into words on anything that is not a letter or digit ("ember-wastes run!" →
     * ember, wastes, run).
     *
     * @param text lower-case text
     * @return the words, without empty pieces
     */
    private static List<String> words(String text) {
        List<String> result = new ArrayList<>();
        // \p{L} is any letter, \p{N} any digit, in any alphabet.
        for (String piece : text.split("[^\\p{L}\\p{N}]+")) {
            if (!piece.isEmpty()) {
                result.add(piece);
            }
        }
        return result;
    }

    /**
     * How many typos a query word may have (docs/SPEC-R2.md section 6.4): none for short words,
     * so "run" does not match "sun", one for 4 to 7 letters, two for 8 or more.
     *
     * @param queryWord a word of the search text
     * @return 0, 1 or 2
     */
    private static int allowedTypos(String queryWord) {
        if (queryWord.length() <= 3) {
            return 0;
        }
        if (queryWord.length() <= 7) {
            return 1;
        }
        return 2;
    }

    /**
     * The Levenshtein edit distance: the fewest single-letter insertions, deletions or
     * substitutions that turn {@code a} into {@code b} ("embr" → "ember" is 1, "kitten" →
     * "sitting" is 3).
     *
     * @param a one word
     * @param b another word
     * @return the distance, 0 when the words are equal
     */
    static int editDistance(String a, String b) {
        // previous[j] = distance between the first i-1 letters of a and the first j letters of b.
        // Starting row: turning "" into the first j letters of b takes j insertions.
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            // Turning the first i letters of a into "" takes i deletions.
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                // 0 if the letters are the same, 1 if one must be substituted.
                int substitution = 1;
                if (a.charAt(i - 1) == b.charAt(j - 1)) {
                    substitution = 0;
                }
                int delete = previous[j] + 1;
                int insert = current[j - 1] + 1;
                int replace = previous[j - 1] + substitution;
                current[j] = Math.min(Math.min(delete, insert), replace);
            }
            previous = current;
        }
        return previous[b.length()];
    }

    /**
     * The home page's rows (run 31, D-120; docs/design/DESIGN.md "Catalog"): the newest visible
     * games, the visible games leaving soonest, one featured game for the hero, and the popular
     * games the caller passes in (from {@link PlayHistoryService#popular(int)}, which needs the
     * play history this class does not read).
     *
     * @param popular the "Popular on GameFlix" row, already computed
     * @return featured (the game leaving soonest, else the newest, else null) and the three rows
     */
    public GameRowsResponse rows(List<GameSummaryResponse> popular) {
        Instant now = clock.instant();

        // Visible games, newest release first (the repository's order).
        List<Game> visible = new ArrayList<>();
        for (Game game : gameRepository.findAllByOrderByReleaseDateDescIdAsc()) {
            if (isVisible(game, now)) {
                visible.add(game);
            }
        }

        // "New on GameFlix": the first ROW_SIZE of them.
        List<GameSummaryResponse> newest = new ArrayList<>();
        for (Game game : visible) {
            if (newest.size() == ROW_SIZE) {
                break;
            }
            newest.add(toSummary(game, now));
        }

        // "Last chance to play": the leaving-soon games, the soonest license end first. List.sort
        // keeps equal ends in their old order, so ties stay newest release first.
        List<Game> leaving = new ArrayList<>();
        for (Game game : visible) {
            if (isLeavingSoon(game, now)) {
                leaving.add(game);
            }
        }
        leaving.sort((first, second) -> first.getLicenseEnd().compareTo(second.getLicenseEnd()));
        List<GameSummaryResponse> leavingSoon = new ArrayList<>();
        for (Game game : leaving) {
            if (leavingSoon.size() == ROW_SIZE) {
                break;
            }
            leavingSoon.add(toSummary(game, now));
        }

        // The hero: the game leaving soonest, else the newest game, else nothing at all.
        GameSummaryResponse featured = null;
        if (!leavingSoon.isEmpty()) {
            featured = leavingSoon.get(0);
        } else if (!newest.isEmpty()) {
            featured = newest.get(0);
        }
        return new GameRowsResponse(featured, newest, leavingSoon, popular);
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
    GameSummaryResponse toSummary(Game game, Instant now) {
        return new GameSummaryResponse(
                game.getId(),
                game.getTitle(),
                game.getShortDescription(),
                game.getCoverImage(),
                genreNames(game),
                currentTierRank(game, now),
                isLeavingSoon(game, now),
                game.getSlug(),
                leavingOn(game, now));
    }

    /**
     * The date a leaving-soon game leaves, in UTC (run 31), for notes such as "Leaves Dec 21".
     *
     * @param game the game
     * @param now  the current moment
     * @return the license end's date, or null when the game is not leaving soon
     */
    LocalDate leavingOn(Game game, Instant now) {
        if (!isLeavingSoon(game, now)) {
            return null;
        }
        return LocalDate.ofInstant(game.getLicenseEnd(), ZoneOffset.UTC);
    }

    /**
     * @param game the game
     * @return its genre names, A to Z (a Set has no order, so sort for a stable response)
     */
    List<String> genreNames(Game game) {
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
