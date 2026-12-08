package com.gameflix.web;

import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameRows;
import com.gameflix.web.dto.GameSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The {@code fragments :: cover-card} fragment, the one card used wherever a game is listed (run
 * 33-catalog-page, spec.md AC-3 and contract "Cover card"; idea.md "Done when" 3;
 * docs/design/DESIGN.md "Cover card").
 *
 * <p>A card is an {@code article.gf-card} with the cover image (alt "&lt;title&gt; cover"), the
 * plan badge by name, a "Leaving soon" badge for a leaving game, the title as the one link to
 * {@code /games/{id}} whose text is exactly the title, the first genre, and an optional note
 * (class {@code gf-note-warn} when it is a warning).
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link CatalogHomeWebTest}. The
 * fragment is rendered through the catalog page: in search mode ({@code /?q=x}) the grid holds
 * the card; in home mode the "Last chance to play" row holds it with its "Leaves" note. Mockito
 * stand-ins for the three service clients; every request is signed out. No server, network or
 * service.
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
class CoverCardWebTest {

    // A Premium (tier 2) game that leaves the catalog on Dec 21.
    private static final GameSummary ORCHARD = CatalogHomeWebTest.game(7L, "Glass Orchard", "Puzzle", 2, true,
            "glass-orchard", LocalDate.of(2026, 12, 21));
    // An Essential (tier 1) game that is not leaving, to be featured in home mode.
    private static final GameSummary TIDEBOUND = CatalogHomeWebTest.game(8L, "Tidebound", "Adventure", 1, false,
            "tidebound", null);

    // An article.gf-card: what is between its tags (class gf-card exactly, not gf-card-title).
    private static final Pattern CARD = Pattern.compile(
            "<article\\b[^>]*class=\"(?:[^\"]*\\s)?gf-card(?:\\s[^\"]*)?\"[^>]*>(.*?)</article>", Pattern.DOTALL);

    // A section.gf-row: what is between its tags.
    private static final Pattern ROW = Pattern.compile(
            "<section\\b[^>]*class=\"[^\"]*\\bgf-row\\b[^\"]*\"[^>]*>(.*?)</section>", Pattern.DOTALL);

    // A link: its opening tag and exactly what is between its tags.
    private static final Pattern LINK = Pattern.compile("(<a\\b[^>]*>)(.*?)</a>", Pattern.DOTALL);

    // An element with class gf-note-warn whose text is exactly "Leaves Dec 21" (spaces allowed).
    private static final Pattern WARN_NOTE = Pattern.compile(
            "<([a-z]+)\\b[^>]*class=\"[^\"]*\\bgf-note-warn\\b[^\"]*\"[^>]*>\\s*Leaves Dec 21\\s*</\\1>");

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
    CoverCardWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Every test: the grid page holds Glass Orchard only; the rows endpoint features Tidebound and
     * puts Glass Orchard in "Last chance to play"; the plans are Essential, Premium, Ultimate.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void catalog() {
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(ORCHARD), 0, 24, 1L, 1));
        when(catalogClient.listGenres()).thenReturn(List.of("Adventure", "Puzzle"));
        when(catalogClient.homeRows()).thenReturn(new GameRows(TIDEBOUND, List.of(), List.of(ORCHARD), List.of()));
        // any() also matches the null token of a signed-out visitor.
        when(subscriptionClient.listPlans(any())).thenReturn(CatalogHomeWebTest.plans());
    }

    /**
     * Rule AC-3 (contract "Cover card"): the grid's card shows the title as the one link to the
     * game, the plan by name, the cover with the title alt, the first genre and the leaving badge.
     * Sends: GET /?q=x signed out; searchGames returns Glass Orchard (id 7, tier 2, Puzzle,
     * leaving soon, slug glass-orchard).
     * Expects: 200; an article.gf-card holding: a link with href="/games/7" and class
     * gf-card-title whose content is exactly "Glass Orchard"; "Premium"; an img with
     * alt="Glass Orchard cover"; "Puzzle"; "Leaving soon".
     */
    @Test
    void gridCard_hasTitleLinkPlanAltAndLeavingBadge() throws Exception {
        String html = page("/?q=x");

        String card = card(html, "Glass Orchard");
        assertNotNull(card, "no article.gf-card for Glass Orchard: " + html);
        assertTrue(hasTitleLink(card, "/games/7", "Glass Orchard"),
                "no <a href=\"/games/7\" class=\"gf-card-title ...\">Glass Orchard</a>: " + card);
        assertTrue(card.contains("Premium"), "the plan badge names the plan (tier 2 = Premium): " + card);
        assertFalse(card.contains("Tier 2"), "the badge says the plan name, not the tier: " + card);
        assertTrue(card.contains("alt=\"Glass Orchard cover\""), "the cover's alt is the title plus \" cover\": " + card);
        assertTrue(card.contains("Puzzle"), "the card shows the genre: " + card);
        assertTrue(card.contains("Leaving soon"), "a leaving game has the \"Leaving soon\" badge: " + card);
    }

    /**
     * Rule AC-3 (contract "Cover card", "Rows": the "Last chance to play" card's note "Leaves MMM d"
     * is in the warning colour).
     * Sends: GET / signed out; rows put Glass Orchard (leavingOn 2026-12-21) in "Last chance to
     * play".
     * Expects: 200; a section.gf-row with "Last chance to play" holding a card for Glass Orchard
     * with an element of class gf-note-warn whose text is "Leaves Dec 21", and a title link to
     * /games/7.
     */
    @Test
    void leavingRowCard_hasWarningNote() throws Exception {
        String html = page("/");

        String row = row(html, "Last chance to play");
        assertNotNull(row, "no section.gf-row with \"Last chance to play\": " + html);
        String card = card(row, "Glass Orchard");
        assertNotNull(card, "no article.gf-card for Glass Orchard in the row: " + row);
        assertTrue(WARN_NOTE.matcher(card).find(),
                "the note \"Leaves Dec 21\" must be in an element with class gf-note-warn: " + card);
        assertTrue(hasTitleLink(card, "/games/7", "Glass Orchard"), "the row card links to the game: " + card);
    }

    // ------------------------------------------------------------------ helpers

    /** Sends GET {@code url} signed out as a browser would, expects 200 and returns the HTML. */
    private String page(String url) throws Exception {
        return mockMvc.perform(get(url).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);
    }

    /** @return the content of the first article.gf-card that mentions {@code title}, or null */
    private static String card(String html, String title) {
        Matcher matcher = CARD.matcher(html);
        while (matcher.find()) {
            if (matcher.group(1).contains(title)) {
                return matcher.group(1);
            }
        }
        return null;
    }

    /** @return the content of the first section.gf-row that contains {@code heading}, or null */
    private static String row(String html, String heading) {
        Matcher matcher = ROW.matcher(html);
        while (matcher.find()) {
            if (matcher.group(1).contains(heading)) {
                return matcher.group(1);
            }
        }
        return null;
    }

    /**
     * @return true when a link with class gf-card-title goes to {@code href} and its content is
     *         exactly {@code title} (no extra tags or spaces)
     */
    private static boolean hasTitleLink(String html, String href, String title) {
        Matcher link = LINK.matcher(html);
        while (link.find()) {
            String tag = link.group(1);
            if (tag.contains("href=\"" + href + "\"") && tag.contains("gf-card-title")
                    && link.group(2).equals(title)) {
                return true;
            }
        }
        return false;
    }
}
