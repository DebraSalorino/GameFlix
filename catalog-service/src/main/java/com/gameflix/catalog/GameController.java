package com.gameflix.catalog;

import com.gameflix.catalog.dto.AccessRulesResponse;
import com.gameflix.catalog.dto.GameDetailResponse;
import com.gameflix.catalog.dto.GamePageResponse;
import com.gameflix.catalog.dto.GameSearchParams;
import com.gameflix.catalog.dto.GameRowsResponse;
import com.gameflix.catalog.dto.GameSummaryResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The four catalog endpoints under {@code /api/v1}.
 *
 * <p>Where it sits: Spring Security has already decided who may call each path
 * ({@link SecurityConfig}); then <b>controller</b> → {@link GameService} → repositories →
 * database. The controller only turns HTTP into method calls; errors become JSON in
 * {@link GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC.md section 6, "Endpoints" (M-03, and the access rules for M-05).
 */
// @RestController: each method's return value is written to the response as JSON (status 200).
// @RequestMapping: every path in this class starts with /api/v1.
@RestController
@RequestMapping("/api/v1")
public class GameController {

    // How many games the home page's "Popular on GameFlix" row shows (run 31).
    private static final int HOME_ROW_SIZE = 12;

    private final GameService gameService;
    private final PlayHistoryService playHistoryService;

    /**
     * @param gameService        the catalog rules
     * @param playHistoryService "Popular on GameFlix" (run 14)
     */
    public GameController(GameService gameService, PlayHistoryService playHistoryService) {
        this.gameService = gameService;
        this.playHistoryService = playHistoryService;
    }

    /**
     * The home page's rows: featured, newest, leaving soon, popular (public; run 31, D-120).
     * Like "popular", a fixed path that wins over {@code /games/{gameId}}.
     *
     * @return the four parts of the catalog home page
     */
    @GetMapping("/games/rows")
    public GameRowsResponse rows() {
        return gameService.rows(playHistoryService.popular(HOME_ROW_SIZE));
    }

    /**
     * "Popular on GameFlix": up to four visible games with the most plays (public; REQ-CAT-019).
     * A fixed path wins over {@code /games/{gameId}}, so "popular" is never read as an id.
     *
     * @return 200 up to four summaries
     */
    @GetMapping("/games/popular")
    public List<GameSummaryResponse> popular() {
        return playHistoryService.popular();
    }

    /**
     * Searches the visible games (public).
     *
     * @param params the optional query parameters q, genre, tier, region, page, size
     * @return 200 with one page of game summaries; 400 if a parameter breaks a rule
     */
    // @GetMapping: handles GET /api/v1/games.
    // @ModelAttribute: build the record from the query parameters, matched by name.
    // @Valid: check the record's rules first (failure → 400).
    @GetMapping("/games")
    public GamePageResponse searchGames(@Valid @ModelAttribute GameSearchParams params) {
        return gameService.searchGames(params);
    }

    /**
     * One visible game's details (public).
     *
     * @param gameId the id from the path
     * @return 200 with the details; 404 {@code {"message":"Game not found"}} if missing or hidden
     */
    // @PathVariable: take gameId from the {gameId} part of the path.
    @GetMapping("/games/{gameId}")
    public GameDetailResponse getGame(@PathVariable Long gameId) {
        return gameService.getVisibleGame(gameId);
    }

    /**
     * The access rules of a PUBLISHED game, inside its licensing window or not (needs a valid
     * token; Subscription calls it).
     *
     * @param gameId the id from the path
     * @return 200 with the rules; 404 if no such game or it is not PUBLISHED; 401 without a valid token
     */
    @GetMapping("/games/{gameId}/access-rules")
    public AccessRulesResponse getAccessRules(@PathVariable Long gameId) {
        return gameService.getAccessRules(gameId);
    }

    /**
     * All genre names (public), for the catalog's genre filter.
     *
     * @return 200 with an array of names, A to Z
     */
    @GetMapping("/genres")
    public List<String> listGenres() {
        return gameService.listGenreNames();
    }
}
