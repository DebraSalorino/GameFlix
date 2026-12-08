package com.gameflix.catalog;

import com.gameflix.catalog.dto.GamePlayCount;
import com.gameflix.catalog.dto.GameSummaryResponse;
import com.gameflix.catalog.dto.PlayHistoryResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Play history per profile, "Popular on GameFlix", and deleting a profile's library.
 *
 * <p>Where it sits: {@link PlayHistoryController} and {@link GameController} →
 * <b>PlayHistoryService</b> → {@link PlayHistoryRepository} and {@link FavoriteRepository}; it asks
 * {@link GameService} whether a game is visible (rule E-2 for tiers).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 6.3 and 6.5 (REQ-CAT-007, 008, 019; REQ-ACC-035).
 */
// @Service: Spring creates one shared instance and injects it where needed.
@Service
public class PlayHistoryService {

    // "Popular on GameFlix" shows at most this many games (SPEC-R2 6.3).
    private static final int POPULAR_LIMIT = 4;

    private final PlayHistoryRepository playHistoryRepository;
    private final FavoriteRepository favoriteRepository;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final Clock clock;

    /**
     * @param playHistoryRepository stores play history
     * @param favoriteRepository    stores favorites (deleted with the library)
     * @param gameRepository        loads games
     * @param gameService           the catalog rules (visible, summaries)
     * @param clock                 the time source
     */
    public PlayHistoryService(PlayHistoryRepository playHistoryRepository, FavoriteRepository favoriteRepository,
                              GameRepository gameRepository, GameService gameService, Clock clock) {
        this.playHistoryRepository = playHistoryRepository;
        this.favoriteRepository = favoriteRepository;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.clock = clock;
    }

    /**
     * Counts one play of a game by the selected profile: the first creates the row, later ones add 1.
     *
     * @param user   the caller (Subscription forwards the user's token after a session starts)
     * @param gameId the game
     * @throws GameNotFoundException if the game does not exist (→ 404)
     */
    public void recordPlay(CurrentUser user, Long gameId) {
        requireProfile(user);
        if (gameId == null || gameRepository.findById(gameId).isEmpty()) {
            throw new GameNotFoundException();
        }
        Instant now = clock.instant();

        PlayHistory.Key key = new PlayHistory.Key(user.profileId(), gameId);
        Optional<PlayHistory> existing = playHistoryRepository.findById(key);
        if (existing.isEmpty()) {
            try {
                playHistoryRepository.save(new PlayHistory(user.profileId(), gameId, user.userId(), now));
                return;
            } catch (DataIntegrityViolationException firstPlayAtTheSameMoment) {
                // A parallel request saved the first play just before (run 14 review): count this
                // one as a repeat instead of failing.
                existing = playHistoryRepository.findById(key);
            }
        }
        // SECURITY: only a row of this very account is counted. Profile ids are signed by Auth and
        // never reused, so another account's row cannot really occur; if it did, this play would
        // be dropped on purpose rather than added to someone else's history.
        if (existing.isPresent() && existing.get().getUserId().equals(user.userId())) {
            PlayHistory row = existing.get();
            row.recordPlay(now);
            playHistoryRepository.save(row);
        }
    }

    /**
     * The selected profile's history, most recently played first; a game past its license stays
     * with {@code available} false (REQ-CAT-007).
     *
     * @param user the caller
     * @return the history
     */
    public List<PlayHistoryResponse> list(CurrentUser user) {
        requireProfile(user);
        Instant now = clock.instant();
        List<PlayHistoryResponse> result = new ArrayList<>();
        for (PlayHistory row : playHistoryRepository.findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(
                user.userId(), user.profileId())) {
            Optional<Game> found = gameRepository.findById(row.getGameId());
            // The foreign key keeps the game row; this only guards against a missing one.
            if (found.isEmpty()) {
                continue;
            }
            Game game = found.get();
            result.add(new PlayHistoryResponse(game.getId(), game.getTitle(), game.getCoverImage(),
                    row.getLastPlayedAt(), row.getPlayCount(), gameService.isVisible(game, now)));
        }
        return result;
    }

    /**
     * "Popular on GameFlix" for an empty search: up to four games (REQ-CAT-019).
     *
     * @return up to four summaries
     */
    public List<GameSummaryResponse> popular() {
        return popular(POPULAR_LIMIT);
    }

    /**
     * "Popular on GameFlix": up to {@code limit} visible games with the most plays over all
     * profiles, then the newest release (REQ-CAT-019). Never-played games count as 0, so with no
     * history at all this is simply the newest games. The home page's row asks for 12 (run 31).
     *
     * @param limit how many games at most
     * @return up to {@code limit} summaries
     */
    public List<GameSummaryResponse> popular(int limit) {
        Instant now = clock.instant();

        // Total plays per game, looked up by game id.
        Map<Long, Long> plays = new HashMap<>();
        for (GamePlayCount count : playHistoryRepository.totalPlaysPerGame()) {
            plays.put(count.gameId(), count.totalPlays());
        }

        // Visible games, newest release first (the repository's order).
        List<Game> visible = new ArrayList<>();
        for (Game game : gameRepository.findAllByOrderByReleaseDateDescIdAsc()) {
            if (gameService.isVisible(game, now)) {
                visible.add(game);
            }
        }

        // Most plays first; List.sort keeps newest release first among equal totals.
        visible.sort((first, second) -> Long.compare(
                plays.getOrDefault(second.getId(), 0L), plays.getOrDefault(first.getId(), 0L)));

        List<GameSummaryResponse> result = new ArrayList<>();
        for (Game game : visible) {
            if (result.size() == limit) {
                break;
            }
            result.add(gameService.toSummary(game, now));
        }
        return result;
    }

    /**
     * Deletes a profile's favorites and play history, only within the caller's own account
     * (docs/SPEC-R2.md section 6.5; called by Auth before it deletes the profile, REQ-ACC-035).
     *
     * @param user      the caller (its {@code sub} limits what can be deleted)
     * @param profileId the profile whose library goes
     */
    // @Transactional: both deletes happen together or not at all.
    @Transactional
    public void deleteLibrary(CurrentUser user, Long profileId) {
        // SECURITY: user_id = the token's sub, so another account's token deletes nothing.
        favoriteRepository.deleteByUserAndProfile(user.userId(), profileId);
        playHistoryRepository.deleteByUserAndProfile(user.userId(), profileId);
    }

    /**
     * @param user the caller
     * @throws ProfileRequiredException when the token carries no profile (→ 409)
     */
    private void requireProfile(CurrentUser user) {
        if (user.profileId() == null) {
            throw new ProfileRequiredException();
        }
    }
}
