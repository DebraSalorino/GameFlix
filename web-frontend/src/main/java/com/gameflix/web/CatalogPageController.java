package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.FavoriteGame;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.PlanInfo;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The catalog pages: the home grid with search and filters, and one game's detail page.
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
        addFavoriteModel(tokenCookie.read(request), model);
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

        model.addAttribute("game", game);
        model.addAttribute("requiredPlanName", requiredPlanName);
        model.addAttribute("tierChangeText", tierChangeText);
        model.addAttribute("viewerState", viewerState);
        return "game";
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
