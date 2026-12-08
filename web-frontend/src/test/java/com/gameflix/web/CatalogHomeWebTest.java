package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameRows;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.PlayedGame;
import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The catalog page {@code /} in its two modes (run 33-catalog-page, spec.md AC-2, AC-4, AC-5 and
 * the page part of AC-8; idea.md "Done when" 2 and 4; docs/design/DESIGN.md "Page layouts:
 * Catalog", "Hero", "Row", "Chips").
 *
 * <p>Home mode (no search, no filter, first page): the hero for the featured game, the genre chips,
 * the rows "Jump back in" (signed in with a profile and some history), "New on GameFlix", "Last
 * chance to play" and "Popular on GameFlix", then "All games". Search or filter mode: no hero and
 * no rows, and Catalog's rows endpoint and the history are not asked.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link CoverImagesWebTest}: the catalog
 * page controller, the interceptors and their registration, the error advice, the profile check,
 * the cover resolver the templates call, and Thymeleaf, with Mockito stand-ins for the three
 * service clients. It sends requests through MockMvc and reads the model and the HTML. No server,
 * network or service.
 */
// @WebMvcTest(CatalogPageController.class): start only the web layer, with this one controller.
@WebMvcTest(CatalogPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice, the profile check and the
// cover resolver the templates call).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class, CoverResolver.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class CatalogHomeWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");

    // The featured game: tier 1, leaving on Dec 21 (the fresh-reset hero, idea.md example).
    private static final GameSummary EMBER = game(5L, "Ember Wastes Run", "Action", 1, true,
            "ember-wastes-run", LocalDate.of(2026, 12, 21));
    // One game for each row, so each row's content can be told apart.
    private static final GameSummary NEW_GAME = game(20L, "Neon Courier", "Racing", 2, false,
            "neon-courier", null);
    private static final GameSummary LEAVING_GAME = game(21L, "Glass Orchard", "Puzzle", 3, true,
            "glass-orchard", LocalDate.of(2026, 12, 14));
    private static final GameSummary POPULAR_GAME = game(22L, "Tidebound", "Adventure", 1, false,
            "tidebound", null);
    // The one game of the "All games" grid.
    private static final GameSummary GRID_GAME = game(30L, "Lantern Moth Puzzleworks", "Puzzle", 1, false,
            "lantern-moth-puzzleworks", null);

    private static final GameRows ROWS = new GameRows(EMBER, List.of(NEW_GAME), List.of(LEAVING_GAME),
            List.of(POPULAR_GAME));

    // A history entry of the selected profile, played on Dec 8 at noon UTC.
    private static final PlayedGame PLAYED = new PlayedGame(23L, "Harbor Ghosts", "https://placehold.co/400x225",
            Instant.parse("2026-12-08T12:00:00Z"), 2, true);

    // The hero section, from its opening tag to its closing tag.
    private static final Pattern HERO = Pattern.compile(
            "<section\\b[^>]*class=\"[^\"]*\\bgf-hero\\b[^\"]*\"[^>]*>(.*?)</section>", Pattern.DOTALL);

    // The genre chips' nav, from its opening tag to its closing tag.
    private static final Pattern CHIPS = Pattern.compile(
            "<nav\\b[^>]*class=\"[^\"]*\\bgf-chips\\b[^\"]*\"[^>]*>(.*?)</nav>", Pattern.DOTALL);

    // A link: its whole opening tag and what is between its tags.
    private static final Pattern LINK = Pattern.compile("(<a\\b[^>]*>)(.*?)</a>", Pattern.DOTALL);

    // An h1 start tag (<h1> or <h1 class=...>), not <h10> or a word starting with h1.
    private static final Pattern H1 = Pattern.compile("<h1[\\s>]");

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    CatalogHomeWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Every test: Catalog's grid page holds one game, the genres are Action and Puzzle, the rows
     * endpoint answers with one game per row, and the plans are Essential (1), Premium (2) and
     * Ultimate (3).
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void catalog() {
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(GRID_GAME), 0, 24, 1L, 1));
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));
        when(catalogClient.homeRows()).thenReturn(ROWS);
        // any() also matches the null token of a signed-out visitor.
        when(subscriptionClient.listPlans(any())).thenReturn(plans());
    }

    // ------------------------------------------------------------------ AC-2: the two modes

    /**
     * Rule AC-2 (contract "Home mode"): with no search and no filter the model holds the featured
     * game and the three row lists, and Catalog's rows endpoint is asked once.
     * Sends: GET / signed out.
     * Expects: 200; model homeMode=true, featured=Ember, rowNewest=[Neon Courier],
     * rowLeaving=[Glass Orchard], rowPopular=[Tidebound], rowJumpBack empty; homeRows called once;
     * listHistory never called (signed out).
     */
    @Test
    void home_noFilter_modelHasFeaturedAndRows() throws Exception {
        MvcResult result = mockMvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(model().attribute("homeMode", true))
                .andExpect(model().attribute("featured", EMBER))
                .andExpect(model().attribute("rowNewest", List.of(NEW_GAME)))
                .andExpect(model().attribute("rowLeaving", List.of(LEAVING_GAME)))
                .andExpect(model().attribute("rowPopular", List.of(POPULAR_GAME)))
                .andReturn();

        Object jumpBack = result.getModelAndView().getModel().get("rowJumpBack");
        assertNotNull(jumpBack, "rowJumpBack must be in the model (an empty list when signed out)");
        assertTrue(((List<?>) jumpBack).isEmpty(), "rowJumpBack must be empty when signed out: " + jumpBack);
        verify(catalogClient, times(1)).homeRows();
        verify(catalogClient, never()).listHistory(any());
    }

    /**
     * Rule AC-2 (contract "Home mode", "Rows", "All games"): the home page HTML shows the hero and
     * the rows in their order, then "All games" with the count.
     * Sends: GET / signed out.
     * Expects: 200; a section with class gf-hero holding "Ember Wastes Run"; the headings "New on
     * GameFlix", "Last chance to play", "Popular on GameFlix" and "All games" in that order; each
     * row's game title; "1 games" under "All games"; no "Jump back in".
     */
    @Test
    void home_noFilter_showsHeroRowsAndAllGames() throws Exception {
        String html = page(get("/"));

        String hero = hero(html);
        assertNotNull(hero, "no section.gf-hero on the home page: " + html);
        assertTrue(hero.contains("Ember Wastes Run"), "the hero shows the featured game: " + hero);

        int newest = html.indexOf("New on GameFlix");
        int leaving = html.indexOf("Last chance to play");
        int popular = html.indexOf("Popular on GameFlix");
        int all = html.indexOf("All games");
        assertTrue(newest >= 0, "\"New on GameFlix\" missing: " + html);
        assertTrue(leaving > newest, "\"Last chance to play\" must follow \"New on GameFlix\"");
        assertTrue(popular > leaving, "\"Popular on GameFlix\" must follow \"Last chance to play\"");
        assertTrue(all > popular, "\"All games\" must follow the rows");

        assertTrue(html.contains("Neon Courier"), "the newest row's game is missing");
        assertTrue(html.contains("Glass Orchard"), "the leaving row's game is missing");
        assertTrue(html.contains("Tidebound"), "the popular row's game is missing");
        assertTrue(html.contains("Lantern Moth Puzzleworks"), "the grid's game is missing");
        assertTrue(html.contains("1 games"), "the count under \"All games\" is missing");
        assertFalse(html.contains("Jump back in"), "no \"Jump back in\" when signed out");
    }

    /**
     * Rule AC-2 (contract "Home mode": any filter → none of the home attributes, and the rows and
     * the history are not asked for): a search shows no hero and no rows.
     * Sends: GET /?q=ember signed in with profile 40 (so a history call would be possible).
     * Expects: 200; model homeMode=false and featured null; no gf-hero and no "New on GameFlix" in
     * the HTML; the result line "1 games for 'ember'"; homeRows and listHistory never called.
     */
    @Test
    void search_noHeroNoRows_rowsAndHistoryNotAsked() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(PLAYED));

        MvcResult result = mockMvc.perform(get("/").param("q", "ember")
                        .cookie(new Cookie("gf_token", "T")).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(model().attribute("homeMode", false))
                .andExpect(model().attribute("featured", nullValue()))
                .andReturn();
        String html = unescape(result.getResponse().getContentAsString(UTF_8));

        assertFalse(html.contains("gf-hero"), "no hero in search mode: " + html);
        assertFalse(html.contains("New on GameFlix"), "no rows in search mode");
        assertFalse(html.contains("Last chance to play"), "no rows in search mode");
        assertFalse(html.contains("Jump back in"), "no history row in search mode");
        assertTrue(html.contains("1 games for 'ember'"), "the result line is missing: " + html);
        verify(catalogClient, never()).homeRows();
        verify(catalogClient, never()).listHistory(anyString());
    }

    /**
     * Rule AC-2 (contract "Home mode": page&gt;0 is not home mode): the second page of everything
     * shows no hero and does not ask for the rows.
     * Sends: GET /?page=1 signed out.
     * Expects: 200; model homeMode=false; no gf-hero; homeRows never called.
     */
    @Test
    void secondPage_isNotHomeMode() throws Exception {
        MvcResult result = mockMvc.perform(get("/").param("page", "1").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(model().attribute("homeMode", false))
                .andReturn();

        assertFalse(result.getResponse().getContentAsString(UTF_8).contains("gf-hero"), "no hero on page 2");
        verify(catalogClient, never()).homeRows();
    }

    /**
     * Rule AC-2 (contract "Home mode", rowJumpBack; DESIGN.md "Page layouts: Catalog"): signed in
     * with a selected profile that has history, "Jump back in" comes first among the rows and
     * holds the played game with the note "Played Dec 8".
     * Sends: GET / with gf_token=T; profile 40 selected; listHistory("T") returns Harbor Ghosts,
     * last played 2026-12-08T12:00Z.
     * Expects: 200; "Jump back in" before "New on GameFlix"; "Harbor Ghosts"; "Played Dec 8".
     */
    @Test
    void home_signedInWithHistory_showsJumpBackIn() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(PLAYED));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        int jumpBack = html.indexOf("Jump back in");
        assertTrue(jumpBack >= 0, "\"Jump back in\" missing: " + html);
        assertTrue(jumpBack < html.indexOf("New on GameFlix"), "\"Jump back in\" is the first row");
        assertTrue(html.contains("Harbor Ghosts"), "the played game is missing");
        assertTrue(html.contains("Played Dec 8"), "the history card's note is missing");
    }

    /**
     * Rule AC-2 (idea.md failure cases: a profile with no history has no "Jump back in" row).
     * Sends: GET / with gf_token=T; profile 40 selected; listHistory("T") returns an empty list.
     * Expects: 200; no "Jump back in"; "New on GameFlix" still shown.
     */
    @Test
    void home_signedInWithoutHistory_noJumpBackIn() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("Jump back in"), "no \"Jump back in\" without history: " + html);
        assertTrue(html.contains("New on GameFlix"), "the other rows still show");
    }

    /**
     * Rule AC-2 (contract "Home mode": a failing rows call leaves the hero and rows out; the page
     * still renders the grid).
     * Sends: GET / signed out; homeRows throws ResourceAccessException.
     * Expects: 200; the grid's game "Lantern Moth Puzzleworks" and "All games"; no gf-hero; no
     * "New on GameFlix" and no "Last chance to play".
     */
    @Test
    void home_rowsFail_gridStillShows() throws Exception {
        when(catalogClient.homeRows()).thenThrow(new ResourceAccessException("Catalog rows down"));

        String html = page(get("/"));

        assertTrue(html.contains("Lantern Moth Puzzleworks"), "the grid must still render: " + html);
        assertTrue(html.contains("All games"), "the grid heading must still render");
        assertFalse(html.contains("gf-hero"), "no hero without rows");
        assertFalse(html.contains("New on GameFlix"), "no rows without rows data");
        assertFalse(html.contains("Last chance to play"), "no rows without rows data");
    }

    // ------------------------------------------------------------------ AC-4: chips

    /**
     * Rule AC-4 (contract "Chips"): the selected genre's chip is marked with aria-current="true"
     * and "All" is not; every chip link keeps tier.
     * Sends: GET /?genre=Puzzle&amp;tier=2 signed out.
     * Expects: 200; a nav.gf-chips; its "Puzzle" link has aria-current="true" and genre=Puzzle;
     * its "All" link has no aria-current and no genre; every chip link has tier=2 and no q or page.
     */
    @Test
    void chips_selectedGenreIsCurrent_andLinksKeepTier() throws Exception {
        String html = page(get("/").param("genre", "Puzzle").param("tier", "2"));

        List<String[]> chips = chipLinks(html);
        String[] puzzle = chip(chips, "Puzzle");
        String[] all = chip(chips, "All");
        assertNotNull(puzzle, "no \"Puzzle\" chip: " + html);
        assertNotNull(all, "no \"All\" chip: " + html);

        assertTrue(puzzle[0].contains("aria-current=\"true\""), "the Puzzle chip is the current one: " + puzzle[0]);
        assertTrue(puzzle[0].contains("genre=Puzzle"), "the Puzzle chip sets genre: " + puzzle[0]);
        assertFalse(all[0].contains("aria-current"), "\"All\" is not current when a genre is chosen: " + all[0]);
        assertFalse(all[0].contains("genre="), "\"All\" clears the genre: " + all[0]);

        for (String[] link : chips) {
            assertTrue(link[0].contains("tier=2"), "every chip keeps tier: " + link[0]);
            assertFalse(link[0].contains("q="), "chips drop the search text: " + link[0]);
            assertFalse(link[0].contains("page="), "chips drop the page: " + link[0]);
        }
    }

    /**
     * Rule AC-4 (contract "Chips": "All" is current when no genre is chosen).
     * Sends: GET / signed out.
     * Expects: 200; the "All" chip has aria-current="true"; the "Puzzle" and "Action" chips do not.
     */
    @Test
    void chips_noGenre_allIsCurrent() throws Exception {
        String html = page(get("/"));

        List<String[]> chips = chipLinks(html);
        String[] all = chip(chips, "All");
        String[] puzzle = chip(chips, "Puzzle");
        String[] action = chip(chips, "Action");
        assertNotNull(all, "no \"All\" chip: " + html);
        assertNotNull(puzzle, "no \"Puzzle\" chip: " + html);
        assertNotNull(action, "no \"Action\" chip: " + html);

        assertTrue(all[0].contains("aria-current=\"true\""), "\"All\" is current with no genre: " + all[0]);
        assertFalse(puzzle[0].contains("aria-current"), "Puzzle is not current: " + puzzle[0]);
        assertFalse(action[0].contains("aria-current"), "Action is not current: " + action[0]);
    }

    // ------------------------------------------------------------------ AC-5: hero action

    /**
     * Rule AC-5 (contract "Hero": signed out → "Details").
     * Sends: GET / signed out; featured is Ember (tier 1).
     * Expects: 200; the hero has a link to /games/5 reading "Details"; no "Play now" on the page;
     * currentSubscription never called.
     */
    @Test
    void hero_signedOut_offersDetails() throws Exception {
        String html = page(get("/"));

        String hero = hero(html);
        assertNotNull(hero, "no section.gf-hero: " + html);
        assertTrue(hasLink(hero, "/games/5", "Details"), "the hero links to the game as \"Details\": " + hero);
        assertFalse(html.contains("Play now"), "no \"Play now\" for a visitor: " + hero);
        verify(subscriptionClient, never()).currentSubscription(any());
    }

    /**
     * Rule AC-5 (contract "Hero": signed in, hasAccess and tierRank &gt;= the game's tier →
     * "Play now").
     * Sends: GET / with gf_token=T; profile 40; currentSubscription("T") is Premium (tier 2) with
     * access; featured is Ember (tier 1).
     * Expects: 200; the hero has a link to /games/5 reading "Play now" and no "Details" link.
     */
    @Test
    void hero_signedInWithIncludingPlan_offersPlayNow() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription(2, true)));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        String hero = hero(html);
        assertNotNull(hero, "no section.gf-hero: " + html);
        assertTrue(hasLink(hero, "/games/5", "Play now"), "the hero offers \"Play now\": " + hero);
        assertFalse(hasLink(hero, "/games/5", "Details"), "\"Play now\" replaces \"Details\": " + hero);
    }

    /**
     * Rule AC-5 (contract "Hero": a subscription without access is not "Play now").
     * Sends: GET / with gf_token=T; profile 40; currentSubscription("T") is Ultimate (tier 3)
     * with hasAccess=false.
     * Expects: 200; the hero offers "Details", not "Play now".
     */
    @Test
    void hero_signedInWithoutAccess_offersDetails() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription(3, false)));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        String hero = hero(html);
        assertNotNull(hero, "no section.gf-hero: " + html);
        assertTrue(hasLink(hero, "/games/5", "Details"), "no access: \"Details\": " + hero);
        assertFalse(hero.contains("Play now"), "no \"Play now\" without access: " + hero);
    }

    // ------------------------------------------------------------------ AC-8: page structure

    /**
     * Rule AC-8 (contract "Headings" and "CSS"): the home page has exactly one h1, and neither
     * JavaScript nor inline styles.
     * Sends: GET / signed out.
     * Expects: 200; exactly one "&lt;h1" start tag, "Game catalog"; no "&lt;script"; no " style=".
     */
    @Test
    void home_oneH1_noScriptNoInlineStyle() throws Exception {
        String html = page(get("/"));

        Matcher h1 = H1.matcher(html);
        int count = 0;
        while (h1.find()) {
            count++;
        }
        assertEquals(1, count, "the home page must have exactly one <h1: " + html);
        assertTrue(html.contains("Game catalog"), "the h1 text is \"Game catalog\"");
        assertFalse(html.contains("<script"), "no JavaScript on the catalog page");
        assertFalse(html.contains(" style="), "no inline styles on the catalog page");
    }

    // ------------------------------------------------------------------ helpers

    // ------------------------------------------------------------------ failure cases (run 33 review)

    /**
     * Rule (run 33 review finding 1): a played game that has left the catalog gets no card in
     * "Jump back in", because its page would say "Game not found".
     * Sends: GET / with gf_token=T; profile 40; history holds only an unavailable game.
     * Expects: 200; no "Jump back in"; no link to /games/23.
     */
    @Test
    void home_unavailableHistoryGame_notInJumpBackIn() throws Exception {
        signedInWithProfile();
        PlayedGame gone = new PlayedGame(23L, "Harbor Ghosts", null, Instant.parse("2026-12-08T12:00:00Z"), 1, false);
        when(catalogClient.listHistory("T")).thenReturn(List.of(gone));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("Jump back in"), "no row for a game that left the catalog: " + html);
        assertFalse(html.contains("href=\"/games/23\""), "no link to the unavailable game");
    }

    /**
     * Rule (run 33 review finding 4; contract "Home mode": the history is an extra).
     * Sends: GET / with gf_token=T; profile 40; listHistory throws.
     * Expects: 200; no "Jump back in"; "New on GameFlix" still shown.
     */
    @Test
    void home_historyFails_noJumpBackIn() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenThrow(new ResourceAccessException("Catalog down"));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("Jump back in"), "no row when the history fails: " + html);
        assertTrue(html.contains("New on GameFlix"), "the other rows still show");
    }

    /**
     * Rule (run 33 review finding 4; contract "Plan names": on failure each badge says "Tier N").
     * Sends: GET / signed out; listPlans throws.
     * Expects: 200; badges "Tier 1" and "Tier 2"; no "Premium".
     */
    @Test
    void home_plansFail_badgesSayTier() throws Exception {
        when(subscriptionClient.listPlans(any())).thenThrow(new ResourceAccessException("Subscription down"));

        String html = page(get("/"));

        assertTrue(html.contains("Tier 1"), "tier badge for Ember: " + html);
        assertTrue(html.contains("Tier 2"), "tier badge for Neon Courier");
        assertFalse(html.contains("Premium"), "no plan names without plans");
    }

    /**
     * Rule (run 33 review finding 4; contract "Hero": "Play now" only when the plan is known to
     * include the game).
     * Sends: GET / with gf_token=T; profile 40; currentSubscription throws.
     * Expects: 200; the hero offers "Details", not "Play now".
     */
    @Test
    void hero_subscriptionFails_offersDetails() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());
        when(subscriptionClient.currentSubscription("T")).thenThrow(new ResourceAccessException("Subscription down"));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        String hero = hero(html);
        assertNotNull(hero, "no section.gf-hero: " + html);
        assertTrue(hasLink(hero, "/games/5", "Details"), "Details when the subscription is unknown: " + hero);
        assertFalse(hero.contains("Play now"), "no Play now when the subscription is unknown");
    }

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected; no favorites. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
        when(catalogClient.listFavorites("T")).thenReturn(List.of());
    }

    /**
     * Sends the request as a browser would, expects 200 and returns the HTML.
     *
     * @param request the GET request
     * @return the HTML, with Thymeleaf's escaped apostrophes turned back into '
     */
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        String html = mockMvc.perform(request.accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);
        return unescape(html);
    }

    /** @return the HTML with &amp;#39; (Thymeleaf's apostrophe) turned back into ' */
    private static String unescape(String html) {
        return html.replace("&#39;", "'");
    }

    /** @return what is inside the first section.gf-hero, or null when there is none */
    private static String hero(String html) {
        Matcher matcher = HERO.matcher(html);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /**
     * The links inside nav.gf-chips.
     *
     * @param html the page
     * @return one {opening tag, text without tags and spaces} pair per chip link; empty when no chips
     */
    private static List<String[]> chipLinks(String html) {
        List<String[]> links = new ArrayList<>();
        Matcher nav = CHIPS.matcher(html);
        if (!nav.find()) {
            return links;
        }
        Matcher link = LINK.matcher(nav.group(1));
        while (link.find()) {
            String text = link.group(2).replaceAll("<[^>]*>", "").trim();
            links.add(new String[] {link.group(1), text});
        }
        return links;
    }

    /** @return the chip link whose text is exactly {@code text}, or null */
    private static String[] chip(List<String[]> chips, String text) {
        for (String[] link : chips) {
            if (link[1].equals(text)) {
                return link;
            }
        }
        return null;
    }

    /** @return true when some link in {@code html} goes to {@code href} and reads {@code text} */
    private static boolean hasLink(String html, String href, String text) {
        Matcher link = LINK.matcher(html);
        while (link.find()) {
            String linkText = link.group(2).replaceAll("<[^>]*>", "").trim();
            if (link.group(1).contains("href=\"" + href + "\"") && linkText.equals(text)) {
                return true;
            }
        }
        return false;
    }

    /** @return Essential (1), Premium (2) and Ultimate (3), cheapest first */
    static List<PlanInfo> plans() {
        return List.of(
                new PlanInfo(1L, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.00"), "USD", 1),
                new PlanInfo(2L, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.00"), "USD", 2),
                new PlanInfo(3L, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.00"), "USD", 4));
    }

    /** @return an active monthly subscription at this tier, with or without access */
    private static CurrentSubscription subscription(int tierRank, boolean hasAccess) {
        return new CurrentSubscription(1L, "Plan " + tierRank, tierRank, "ACTIVE", "MONTHLY", "USD",
                Instant.parse("2027-01-08T00:00:00Z"), 2, hasAccess, null, null, "OK", null);
    }

    /** @return a catalog card with one genre and the given tier, leaving state and slug */
    static GameSummary game(Long gameId, String title, String genre, int tier, boolean leavingSoon,
                            String slug, LocalDate leavingOn) {
        return new GameSummary(gameId, title, "Short.", null, List.of(genre), tier, leavingSoon, slug, leavingOn);
    }
}
