package com.gameflix.catalog;

import com.gameflix.catalog.dto.FavoriteResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A profile's favorite games: list, add (only visible games, once), remove.
 *
 * <p>Where it sits: {@link FavoriteController} → <b>FavoriteService</b> →
 * {@link FavoriteRepository}; it asks {@link GameService} whether a game is visible and which tier
 * is in effect (rule E-2).
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.2 (REQ-CAT-012, 013).
 */
// @Service: Spring creates one shared instance and injects it where needed.
@Service
public class FavoriteService {

    private final FavoriteRepository favoriteRepository;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final Clock clock;

    /**
     * @param favoriteRepository stores favorites
     * @param gameRepository     loads games
     * @param gameService        the catalog rules (visible, leaving soon, current tier)
     * @param clock              the time source
     */
    public FavoriteService(FavoriteRepository favoriteRepository, GameRepository gameRepository,
                           GameService gameService, Clock clock) {
        this.favoriteRepository = favoriteRepository;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.clock = clock;
    }

    /**
     * The selected profile's favorites, newest first; a game that left the catalog stays with
     * {@code available} false.
     *
     * @param user the caller (from the token)
     * @return the favorites
     */
    public List<FavoriteResponse> list(CurrentUser user) {
        requireProfile(user);
        Instant now = clock.instant();
        List<FavoriteResponse> result = new ArrayList<>();
        // SECURITY: filter on the account too, not only the profile id.
        for (Favorite favorite : favoriteRepository.findByUserIdAndIdProfileIdOrderByCreatedAtDesc(
                user.userId(), user.profileId())) {
            Optional<Game> found = gameRepository.findById(favorite.getGameId());
            // The foreign key keeps the game row; this only guards against a missing one.
            if (found.isEmpty()) {
                continue;
            }
            Game game = found.get();
            boolean available = gameService.isVisible(game, now);
            result.add(new FavoriteResponse(game.getId(), game.getTitle(), game.getShortDescription(),
                    game.getCoverImage(), gameService.genreNames(game), gameService.currentTierRank(game, now),
                    gameService.isLeavingSoon(game, now), available));
        }
        return result;
    }

    /**
     * Adds a visible game to the selected profile's favorites. Adding it again changes nothing.
     *
     * @param user   the caller
     * @param gameId the game
     * @throws GameNotFoundException if the game does not exist or is not visible (→ 404)
     */
    public void add(CurrentUser user, Long gameId) {
        requireProfile(user);
        Instant now = clock.instant();

        // Only games the public can see may be added (SPEC-R2 6.2: 404 for a game that is not visible).
        Optional<Game> found = gameRepository.findById(gameId);
        if (found.isEmpty() || !gameService.isVisible(found.get(), now)) {
            throw new GameNotFoundException();
        }

        // Already a favorite: nothing to do (PUT is repeatable).
        Favorite.Key key = new Favorite.Key(user.profileId(), gameId);
        if (favoriteRepository.existsById(key)) {
            return;
        }
        try {
            favoriteRepository.save(new Favorite(user.profileId(), gameId, user.userId(), now));
        } catch (DataIntegrityViolationException addedAtTheSameMoment) {
            // Best effort: if a parallel request added the same favorite first, the primary key
            // refuses the second row, and the result is the same.
        }
    }

    /**
     * Removes a game from the selected profile's favorites (nothing happens if it is not there).
     *
     * @param user   the caller
     * @param gameId the game
     */
    public void remove(CurrentUser user, Long gameId) {
        requireProfile(user);
        Optional<Favorite> found = favoriteRepository.findById(new Favorite.Key(user.profileId(), gameId));
        // SECURITY: only a row of this very account is deleted.
        if (found.isPresent() && found.get().getUserId().equals(user.userId())) {
            favoriteRepository.delete(found.get());
        }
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
