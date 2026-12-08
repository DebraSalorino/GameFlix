package com.gameflix.web;

import com.gameflix.web.dto.AccessCheck;
import com.gameflix.web.dto.AccessCheckCondition;
import com.gameflix.web.dto.AccessRow;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.FavoriteGame;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameRows;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.GenreChip;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.PlayedGame;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The catalog pages: the home page (hero, genre chips, rows and the grid of all games, run 33)
 * with search and filters, and one game's detail page.
 *
 * <p>Where it sits: browser → <b>CatalogPageController</b> → {@link CatalogClient} (and
 * {@link SubscriptionClient} on the detail page) → services; then a Thymeleaf template turns the
 * model into HTML.
 *
 * <p>Satisfies docs/SPEC.md section 8, pages {@code GET /} and {@code GET /games/{id}} (M-03).
 */
// @Controller: methods return the name of a template to render (not JSON).
@Controller
public class CatalogPageController {

    // What the detail page shows, depending on who is looking (docs/SPEC.md section 8).
    static final String VIEWER_SIGNED_OUT = "signedOut";
    static final String VIEWER_NO_PLAN = "noPlan";
    static final String VIEWER_INCLUDED = "included";
    static final String VIEWER_UPGRADE = "upgrade";
    // A subscription exists but gives no access now (for example payment overdue; run 15).
    static final String VIEWER_NO_ACCESS = "noAccess";

    // "Dec 17, 2026", in UTC (the time the schedule uses), with English month names.
    private static final DateTimeFormatter TIER_CHANGE_DATE =
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);

    // "Dec 21": the short date on the cards' notes, in UTC, with English month names (run 33).
    private static final DateTimeFormatter SHORT_DATE =
            DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneOffset.UTC);

    // "December 21, 2026": the game page's long dates (run 35), in UTC, with English month names.
    private static final DateTimeFormatter LONG_DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);

    // At most this many cards in "More like this" (run 35).
    static final int MORE_LIKE_THIS_SIZE = 6;

    // At most this many cards in "Jump back in" (the same as Catalog's other rows).
    static final int ROW_SIZE = 12;

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(CatalogPageController.class);

    private final CatalogClient catalogClient;
    private final SubscriptionClient subscriptionClient;
    private final TokenCookie tokenCookie;

    /**
     * @param catalogClient      games and genres
     * @param subscriptionClient plans and the current subscription (detail page)
     * @param tokenCookie        reads the sign-in cookie
     */
    public CatalogPageController(CatalogClient catalogClient, SubscriptionClient subscriptionClient,
                                 TokenCookie tokenCookie) {
        this.catalogClient = catalogClient;
        this.subscriptionClient = subscriptionClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * The home page: catalog grid, search box, genre/tier/region filters, paging, and an empty
     * state with the active filters and a "Clear filters" link.
     *
     * @param q      search text (optional)
     * @param genre  genre name (optional)
     * @param tier   1 to 3 (optional)
     * @param region US, EU or UK (optional)
     * @param page   page number from 0 (optional)
     * @param model  the data handed to the template
     * @return the {@code index} template
     */
    // @GetMapping("/"): handles GET /. @RequestParam(required = false): the query parameter may be
    // missing, and then the variable is null.
    @GetMapping("/")
    public String home(@RequestParam(required = false) String q,
                       @RequestParam(required = false) String genre,
                       @RequestParam(required = false) Integer tier,
                       @RequestParam(required = false) String region,
                       @RequestParam(required = false) Integer page,
                       HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);

        // Ask Catalog for this page of games and for the genre names of the filter.
        GamePage games = catalogClient.searchGames(q, genre, tier, region, page);
        List<String> genres = catalogClient.listGenres();

        // Describe the filters in use, for the "No games matched" message.
        List<String> activeFilters = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            activeFilters.add("Search: " + q);
        }
        if (genre != null && !genre.isBlank()) {
            activeFilters.add("Genre: " + genre);
        }
        if (tier != null) {
            activeFilters.add("Available at tier " + tier);
        }
        if (region != null && !region.isBlank()) {
            activeFilters.add("Region: " + region);
        }

        // Links to the previous and next pages keep the same filters; null means "no such page".
        String previousPageUrl = null;
        if (games.page() > 0) {
            previousPageUrl = pageUrl(q, genre, tier, region, games.page() - 1);
        }
        String nextPageUrl = null;
        if (games.page() + 1 < games.totalPages()) {
            nextPageUrl = pageUrl(q, genre, tier, region, games.page() + 1);
        }

        // Favorite buttons when a profile is selected (run 10's profile, run 13's favorites);
        // after adding or removing, come back to this same page with the same filters.
        addFavoriteModel(token, model);
        model.addAttribute("returnTo", returnTo(request));

        // Nothing matched: offer popular games instead (REQ-CAT-019). They are an extra, so a
        // failure just leaves them out.
        List<GameSummary> popular = new ArrayList<>();
        if (games.content().isEmpty()) {
            try {
                popular = catalogClient.popularGames();
            } catch (RestClientException popularUnavailable) {
                log.warn("Popular games could not be loaded: {}", popularUnavailable.getMessage());
            }
        }
        model.addAttribute("popular", popular);

        // Run 33: the plan name on each card ("Premium" for tier 2), the genre chips, and, on the
        // first page with no search or filter, the hero and the rows.
        model.addAttribute("planNames", planNames(token));
        model.addAttribute("genreChips", genreChips(genres, genre, tier, region));
        boolean homeMode = activeFilters.isEmpty() && (page == null || page == 0);
        addHomeRows(homeMode, token, model);

        // Above the grid in search or filter mode: "7 games for 'ember'", or "12 games".
        String resultLine = games.totalElements() + " games";
        if (q != null && !q.isBlank()) {
            resultLine = resultLine + " for '" + q + "'";
        }
        model.addAttribute("resultLine", resultLine);

        model.addAttribute("games", games);
        model.addAttribute("genres", genres);
        model.addAttribute("q", q);
        model.addAttribute("genre", genre);
        model.addAttribute("tier", tier);
        model.addAttribute("region", region);
        model.addAttribute("activeFilters", activeFilters);
        model.addAttribute("previousPageUrl", previousPageUrl);
        model.addAttribute("nextPageUrl", nextPageUrl);
        return "index";
    }

    /**
     * Puts the hero and the rows into the model (run 33, DESIGN.md "Page layouts: Catalog"):
     * {@code featured}, {@code rowNewest}, {@code rowLeaving}, {@code rowPopular},
     * {@code rowJumpBack}, the cards' notes and {@code featuredPlayable}. Outside home mode they
     * stay empty and no service is asked. The rows are extras: if a call fails, the page shows
     * the grid without them.
     *
     * @param homeMode true on the first page with no search and no filter
     * @param token    the access token, or null when signed out
     * @param model    the page's data
     */
    private void addHomeRows(boolean homeMode, String token, Model model) {
        GameSummary featured = null;
        List<GameSummary> rowNewest = new ArrayList<>();
        List<GameSummary> rowLeaving = new ArrayList<>();
        List<GameSummary> rowPopular = new ArrayList<>();
        List<GameSummary> rowJumpBack = new ArrayList<>();
        // A note under some cards: "Leaves Dec 21" or "Played Dec 5", by game id.
        Map<Long, String> leavingNotes = new HashMap<>();
        Map<Long, String> playedNotes = new HashMap<>();
        boolean featuredPlayable = false;

        if (homeMode) {
            try {
                GameRows rows = catalogClient.homeRows();
                if (rows != null) {
                    featured = rows.featured();
                    rowNewest = listOrEmpty(rows.newest());
                    rowLeaving = listOrEmpty(rows.leavingSoon());
                    rowPopular = listOrEmpty(rows.popular());
                }
            } catch (RestClientException rowsUnavailable) {
                log.warn("Home rows could not be loaded: {}", rowsUnavailable.getMessage());
            }
            for (GameSummary game : rowLeaving) {
                if (game.leavingOn() != null) {
                    leavingNotes.put(game.gameId(), "Leaves " + SHORT_DATE.format(game.leavingOn()));
                }
            }
            // "Jump back in": only with a selected profile (the favorites check above found one).
            if (Boolean.TRUE.equals(model.getAttribute("showFavorites"))) {
                addJumpBack(token, rowJumpBack, playedNotes);
            }
            if (featured != null && token != null) {
                featuredPlayable = planIncludes(token, featured.tierRequired());
            }
        }
        model.addAttribute("homeMode", homeMode);
        model.addAttribute("featured", featured);
        model.addAttribute("featuredWide", featured == null ? null : CoverResolver.wide(featured.slug(), featured.coverImage()));
        model.addAttribute("featuredPlayable", featuredPlayable);
        // The hero's own "Leaves Dec 21", from the featured game itself (not from a row).
        String featuredLeaving = null;
        if (featured != null && featured.leavingOn() != null) {
            featuredLeaving = "Leaves " + SHORT_DATE.format(featured.leavingOn());
        }
        model.addAttribute("featuredLeaving", featuredLeaving);
        model.addAttribute("rowNewest", rowNewest);
        model.addAttribute("rowLeaving", rowLeaving);
        model.addAttribute("rowPopular", rowPopular);
        model.addAttribute("rowJumpBack", rowJumpBack);
        model.addAttribute("leavingNotes", leavingNotes);
        model.addAttribute("playedNotes", playedNotes);
    }

    /**
     * Fills "Jump back in" with the profile's last played games (at most {@link #ROW_SIZE}, most
     * recent first, as the history page lists them), turned into summaries so the same card
     * fragment shows them. A failure leaves the row out.
     */
    private void addJumpBack(String token, List<GameSummary> rowJumpBack, Map<Long, String> playedNotes) {
        try {
            List<PlayedGame> history = catalogClient.listHistory(token);
            if (history == null) {
                return;
            }
            for (PlayedGame played : history) {
                if (rowJumpBack.size() == ROW_SIZE) {
                    break;
                }
                // A game that has left the catalog cannot be opened again: no card for it.
                if (!played.available()) {
                    continue;
                }
                // No genres or tier in the history: the card shows no plan badge and no genre.
                rowJumpBack.add(new GameSummary(played.gameId(), played.title(), null, played.coverImage(),
                        List.of(), 0, false, null, null));
                if (played.lastPlayedAt() != null) {
                    playedNotes.put(played.gameId(), "Played " + SHORT_DATE.format(played.lastPlayedAt()));
                }
            }
        } catch (RestClientException historyUnavailable) {
            log.warn("Play history could not be loaded for the catalog page: {}", historyUnavailable.getMessage());
        }
    }

    /**
     * @param token    the access token
     * @param tierRank the featured game's tier
     * @return true when the user's subscription gives access now and its tier reaches the game
     *         (the hero then says "Play now"; otherwise "Details")
     */
    private boolean planIncludes(String token, int tierRank) {
        try {
            Optional<CurrentSubscription> current = subscriptionClient.currentSubscription(token);
            return current.isPresent() && current.get().hasAccess() && current.get().tierRank() >= tierRank;
        } catch (RestClientException subscriptionUnavailable) {
            log.warn("Subscription could not be loaded for the catalog page: {}", subscriptionUnavailable.getMessage());
            return false;
        }
    }

    /**
     * Plan names by tier ({1: "Essential", 2: "Premium", 3: "Ultimate"}) for the cards' badges.
     * A tier with no plan (for example when the plans cannot be loaded) says "Tier N".
     *
     * @param token the access token, or null
     * @return tier rank → plan name
     */
    private Map<Integer, String> planNames(String token) {
        List<PlanInfo> plans = null;
        try {
            plans = subscriptionClient.listPlans(token);
        } catch (RestClientException plansUnavailable) {
            log.warn("Plans could not be loaded for the catalog page: {}", plansUnavailable.getMessage());
        }
        return planNamesFrom(plans);
    }

    /**
     * @param plans the plans, or null
     * @return tier rank → plan name, with "Tier N" for a tier no plan has
     */
    private static Map<Integer, String> planNamesFrom(List<PlanInfo> plans) {
        Map<Integer, String> names = new HashMap<>();
        if (plans != null) {
            for (PlanInfo plan : plans) {
                names.putIfAbsent(plan.tierRank(), plan.name());
            }
        }
        for (int tierRank = 1; tierRank <= 3; tierRank++) {
            names.putIfAbsent(tierRank, "Tier " + tierRank);
        }
        return names;
    }

    /**
     * The genre chips: "All", then each genre. Each link keeps the tier and region filters and
     * drops the search and the page (a new genre starts at page 1).
     *
     * @param genres   every genre name
     * @param selected the genre in use, or null
     * @return the chips in order
     */
    private List<GenreChip> genreChips(List<String> genres, String selected, Integer tier, String region) {
        boolean noGenre = selected == null || selected.isBlank();
        List<GenreChip> chips = new ArrayList<>();
        chips.add(new GenreChip("All", filterUrl(null, tier, region), noGenre));
        for (String name : genres) {
            chips.add(new GenreChip(name, filterUrl(name, tier, region), name.equals(selected)));
        }
        return chips;
    }

    /**
     * @return {@code /?genre=...&tier=...&region=...} with only the values that are set
     */
    private static String filterUrl(String genre, Integer tier, String region) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/");
        if (genre != null) {
            builder.queryParam("genre", genre);
        }
        if (tier != null) {
            builder.queryParam("tier", tier);
        }
        if (region != null && !region.isBlank()) {
            builder.queryParam("region", region);
        }
        return builder.encode().build().toUriString();
    }

    /**
     * @param list a list from a service, possibly null
     * @return the list, or an empty one
     */
    private static List<GameSummary> listOrEmpty(List<GameSummary> list) {
        if (list == null) {
            return new ArrayList<>();
        }
        return list;
    }

    /**
     * One game's page. What it offers depends on who is looking: not signed in → Register; signed
     * in without a plan → Subscribe; plan covers the tier → "Included in your plan" and Play; plan
     * too low → "Upgrade to {plan} to play".
     *
     * @param gameId  the id from the path
     * @param request the browser's request (for the cookie)
     * @param model   the data handed to the template
     * @return the {@code game} template
     */
    // @PathVariable: take gameId from the {gameId} part of the path.
    @GetMapping("/games/{gameId}")
    public String gameDetail(@PathVariable Long gameId, HttpServletRequest request, Model model) {
        // A missing or hidden game is a 404 from Catalog, which ServiceErrorHandler shows as the error page.
        GameDetail game = catalogClient.getGame(gameId);
        String token = tokenCookie.read(request);

        // The plan names, to say which plan includes this game.
        List<PlanInfo> plans = subscriptionClient.listPlans(token);
        String requiredPlanName = planNameForTier(plans, game.tierRequired());

        // Decide what this viewer can do.
        String viewerState;
        if (token == null) {
            viewerState = VIEWER_SIGNED_OUT;
        } else {
            Optional<CurrentSubscription> current = subscriptionClient.currentSubscription(token);
            if (current.isEmpty()) {
                viewerState = VIEWER_NO_PLAN;
            } else if (!current.get().hasAccess()) {
                // "Current" no longer means "can play": the service's hasAccess decides (rule E-3).
                viewerState = VIEWER_NO_ACCESS;
            } else if (current.get().tierRank() >= game.tierRequired()) {
                viewerState = VIEWER_INCLUDED;
            } else {
                viewerState = VIEWER_UPGRADE;
            }
        }

        // A scheduled tier change: "Moves to Premium on Dec 17, 2026" (docs/SPEC-R2.md section 8.2).
        String tierChangeText = null;
        if (game.upcomingTierChange() != null) {
            String newPlanName = planNameForTier(plans, game.upcomingTierChange().tierRank());
            String date = TIER_CHANGE_DATE.format(game.upcomingTierChange().effectiveFrom());
            tierChangeText = "Moves to " + newPlanName + " on " + date;
        }

        addFavoriteModel(token, model);
        model.addAttribute("returnTo", returnTo(request));
        addGamePageExtras(game, token, viewerState, plans, model);

        model.addAttribute("game", game);
        model.addAttribute("requiredPlanName", requiredPlanName);
        model.addAttribute("tierChangeText", tierChangeText);
        model.addAttribute("viewerState", viewerState);
        return "game";
    }

    /**
     * The game page's run 35 additions (DESIGN.md "Page layouts: Game page"): the "Your access"
     * checklist from Subscription's explanation (signed in only), the sessions line under "Play",
     * the leaving-soon notice and badge, the breadcrumb's genre, the release date, the plan names
     * and "More like this". The checklist and "More like this" are extras: if their call fails the
     * page still renders (the checklist then says it is unavailable).
     *
     * @param game        the game
     * @param token       the access token, or null when signed out
     * @param viewerState what the viewer can do (one of the VIEWER_ values)
     * @param plans       the plans, cheapest first
     * @param model       the page's data
     */
    private void addGamePageExtras(GameDetail game, String token, String viewerState, List<PlanInfo> plans,
                                   Model model) {
        AccessCheck accessCheck = null;
        boolean accessUnavailable = false;
        List<AccessRow> accessRows = new ArrayList<>();
        String sessionCounts = null;
        if (token != null) {
            try {
                accessCheck = subscriptionClient.accessCheck(token, game.gameId());
            } catch (RestClientException accessCheckFailed) {
                accessUnavailable = true;
                log.warn("Access details could not be loaded for game {}: {}", game.gameId(), accessCheckFailed.getMessage());
            }
        }
        // An answer without conditions explains nothing: treat it like a failed call.
        if (token != null && !accessUnavailable && (accessCheck == null || accessCheck.conditions() == null
                || accessCheck.conditions().isEmpty())) {
            accessUnavailable = true;
        }
        if (accessCheck != null && accessCheck.conditions() != null) {
            for (AccessCheckCondition condition : accessCheck.conditions()) {
                accessRows.add(new AccessRow(accessLabel(condition.key()), condition.passed(), condition.detail()));
                // "1 of 2 in use" → "1 of 2", for "Playing as Debra. 1 of 2 sessions in use."
                if ("SESSIONS".equals(condition.key()) && VIEWER_INCLUDED.equals(viewerState) && condition.detail() != null) {
                    sessionCounts = condition.detail().replace(" in use", "");
                }
            }
        }
        model.addAttribute("accessCheck", accessCheck);
        model.addAttribute("accessUnavailable", accessUnavailable);
        model.addAttribute("accessRows", accessRows);
        model.addAttribute("sessionCounts", sessionCounts);

        // "Leaves GameFlix on December 21, 2026." and the badge "Leaving Dec 21".
        String leavingText = null;
        String badgeLeaving = null;
        if (game.leavingOn() != null) {
            leavingText = "Leaves GameFlix on " + LONG_DATE.format(game.leavingOn()) + ".";
            badgeLeaving = "Leaving " + SHORT_DATE.format(game.leavingOn());
        }
        model.addAttribute("leavingText", leavingText);
        model.addAttribute("badgeLeaving", badgeLeaving);
        String releasedText = null;
        if (game.releaseDate() != null) {
            releasedText = LONG_DATE.format(game.releaseDate());
        }
        model.addAttribute("releasedText", releasedText);

        String firstGenre = null;
        if (game.genres() != null && !game.genres().isEmpty()) {
            firstGenre = game.genres().get(0);
        }
        model.addAttribute("breadcrumbGenre", firstGenre);
        // The wide art (16:9) when the game has it, else null and the page shows the cover.
        model.addAttribute("wideArt", CoverResolver.wide(null, game.coverImage()));
        model.addAttribute("planNames", planNamesFrom(plans));

        // "More like this": up to 6 other visible games of the first genre (the normal search).
        List<GameSummary> moreLikeThis = new ArrayList<>();
        if (firstGenre != null) {
            try {
                GamePage sameGenre = catalogClient.searchGames(null, firstGenre, null, null, null);
                if (sameGenre != null && sameGenre.content() != null) {
                    for (GameSummary other : sameGenre.content()) {
                        if (moreLikeThis.size() == MORE_LIKE_THIS_SIZE) {
                            break;
                        }
                        if (!game.gameId().equals(other.gameId())) {
                            moreLikeThis.add(other);
                        }
                    }
                }
            } catch (RestClientException searchFailed) {
                log.warn("More like this could not be loaded for game {}: {}", game.gameId(), searchFailed.getMessage());
            }
        }
        model.addAttribute("moreLikeThis", moreLikeThis);
    }

    /**
     * @param key a condition key from Subscription
     * @return its label on the page ("SUBSCRIPTION" → "Subscription"), or the key itself
     */
    static String accessLabel(String key) {
        if (key == null) {
            return "";
        }
        switch (key) {
            case "SUBSCRIPTION":
                return "Subscription";
            case "PLAN":
                return "Plan";
            case "AVAILABILITY":
                return "Availability";
            case "REGION":
                return "Region";
            case "SESSIONS":
                return "Sessions";
            default:
                return key;
        }
    }

    /**
     * Puts {@code showFavorites} and {@code favoriteIds} into the model: the favorite buttons
     * appear only when the user is signed in with a selected profile (docs/SPEC-R2.md section 8.2).
     *
     * @param token the access token, or null when signed out
     * @param model the page's data
     */
    private void addFavoriteModel(String token, Model model) {
        Set<Long> favoriteIds = new HashSet<>();
        boolean showFavorites = false;
        if (token != null) {
            try {
                for (FavoriteGame favorite : catalogClient.listFavorites(token)) {
                    favoriteIds.add(favorite.gameId());
                }
                showFavorites = true;
            } catch (HttpClientErrorException.Conflict noProfileSelected) {
                // 409 "Choose a profile first": no buttons until a profile is chosen.
            } catch (RestClientException favoritesUnavailable) {
                // The buttons are extras: if the favorites call fails, browsing still works, just
                // without them (run 13 review). The page's own calls report real errors.
                log.warn("Favorites could not be loaded for the catalog page: {}", favoritesUnavailable.getMessage());
            }
        }
        model.addAttribute("showFavorites", showFavorites);
        model.addAttribute("favoriteIds", favoriteIds);
    }

    /**
     * This page's own address (path and query), used as the favorite forms' {@code returnTo}.
     *
     * @param request the browser's request
     * @return for example {@code /?genre=Puzzle}
     */
    private static String returnTo(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query == null) {
            return request.getRequestURI();
        }
        return request.getRequestURI() + "?" + query;
    }

    /**
     * @param plans    the plans, cheapest first
     * @param tierRank a game's tier
     * @return the name of the cheapest plan whose tier reaches it, for example "Premium"
     */
    static String planNameForTier(List<PlanInfo> plans, int tierRank) {
        for (PlanInfo plan : plans) {
            if (plan.tierRank() >= tierRank) {
                return plan.name();
            }
        }
        return "a higher plan";
    }

    /**
     * Builds a home-page URL with the filters that have a value and the given page number, for
     * example {@code /?genre=Puzzle&page=1}. The builder encodes special characters safely.
     *
     * @return the URL as text
     */
    private String pageUrl(String q, String genre, Integer tier, String region, int page) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/");
        if (q != null && !q.isBlank()) {
            builder.queryParam("q", q);
        }
        if (genre != null && !genre.isBlank()) {
            builder.queryParam("genre", genre);
        }
        if (tier != null) {
            builder.queryParam("tier", tier);
        }
        if (region != null && !region.isBlank()) {
            builder.queryParam("region", region);
        }
        builder.queryParam("page", page);
        return builder.encode().build().toUriString();
    }
}
