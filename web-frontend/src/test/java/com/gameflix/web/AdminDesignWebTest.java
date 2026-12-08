package com.gameflix.web;

import com.gameflix.web.dto.AdminGameDetail;
import com.gameflix.web.dto.TierEntry;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The redesigned administration home and admin game page (run 37-admin-and-polish, spec.md AC-5
 * and AC-6 and the contract rows "/admin" and "/admin/games/{id}"; idea.md "Behavior"
 * (administrator pages) and "Done when" 4; docs/SPEC-R2.md section 8.3).
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link AdminPagesWebTest}. It starts
 * {@link AdminPageController}, the error advice, the profile check, the interceptors and
 * Thymeleaf, with Mockito stand-ins for the three service clients, and reads the HTML. No server,
 * network or service.
 */
// @WebMvcTest(AdminPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AdminPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AdminDesignWebTest {

    // The seeded administrator and an ordinary user, as GET /api/users/me describes them.
    private static final UserProfile ADMIN = new UserProfile(1L, "admin", "admin@gameflix.test", "ADMIN", "US",
            false, null, 0);
    private static final UserProfile USER = new UserProfile(12L, "debra_s", "debra@example.test", "USER", "US",
            false, null, 1);

    // A game whose cover is stored the way the seed data stores it ("/covers/<slug>.jpg"), so the
    // page's cover comes from CoverResolver, not from an outside address.
    private static final String SLUG = "frost-harbor";
    private static final String STORED_COVER = "/covers/frost-harbor.jpg";
    private static final AdminGameDetail FROST_HARBOR = new AdminGameDetail(7L, "Frost Harbor", SLUG,
            "A quiet puzzle.", "A quiet puzzle in a frozen port.", "Northwind", "Northwind Studio",
            LocalDate.of(2026, 11, 1), STORED_COVER, List.of("Puzzle"), List.of("EU", "US"),
            Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-12-31T00:00:00Z"), "DRAFT", 2,
            List.of(new TierEntry(30L, 2, Instant.parse("2000-01-01T00:00:00Z"))));

    // An opening <a ...> tag, and an attribute's value inside a tag.
    private static final Pattern ANCHOR_TAG = Pattern.compile("<a\\s[^>]*>");
    private static final Pattern CLASS_VALUE = Pattern.compile("\\sclass=\"([^\"]*)\"");
    private static final Pattern HREF_VALUE = Pattern.compile("\\shref=\"([^\"]*)\"");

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
    AdminDesignWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ /admin

    /**
     * Rule AC-5 (idea.md "Failure case": a non-administrator still gets the 404 page): /admin is
     * the 404 page for an ordinary user.
     * Sends: GET /admin with gf_token=T where me("T") has role USER.
     * Expects: 404; "We could not find that page."; no gf-admin-link on the page.
     */
    @Test
    void adminIndex_forUser_isThe404Page() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        String html = mockMvc.perform(get("/admin").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("We could not find that page."), "the 404 page: " + html);
        assertFalse(html.contains("gf-admin-link"), "no admin panels on the 404 page");
    }

    /**
     * Rule AC-5 (spec.md "/admin": three a.gf-panel.gf-admin-link with the existing three hrefs,
     * each with an h2): the administration home is three link panels.
     * Sends: GET /admin with gf_token=T where me("T") has role ADMIN.
     * Expects: 200; exactly three a tags whose class list has gf-admin-link (and gf-panel), linking
     * to /admin/games, /admin/accounts and /admin/audit in that order; a div.gf-admin-links; at
     * least three h2 elements; the h1 "Administration".
     */
    @Test
    void adminIndex_forAdmin_isThreeLinkPanels() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        String html = page("/admin");

        List<String> hrefs = new ArrayList<>();
        Matcher anchor = ANCHOR_TAG.matcher(html);
        while (anchor.find()) {
            String tag = anchor.group();
            List<String> classes = classesOf(tag);
            if (classes.contains("gf-admin-link")) {
                assertTrue(classes.contains("gf-panel"), "each admin link is a panel: " + tag);
                hrefs.add(attribute(HREF_VALUE, tag));
            }
        }
        assertEquals(List.of("/admin/games", "/admin/accounts", "/admin/audit"), hrefs,
                "the three admin link panels: " + html);
        assertTrue(Pattern.compile("<div[^>]*class=\"([^\"]*\\s)?gf-admin-links(\\s[^\"]*)?\"").matcher(html).find(),
                "the panels sit in div.gf-admin-links");
        assertTrue(count(html, "<h2") >= 3, "each panel has an h2");
        assertTrue(Pattern.compile("<h1[^>]*>\\s*Administration\\s*</h1>").matcher(html).find(),
                "the h1 Administration");
    }

    // ------------------------------------------------------------------ /admin/games/{id}

    /**
     * Rule AC-6 (spec.md "/admin/games/{id}": the cover, adminCover = CoverResolver.cover(slug,
     * coverImage), alt=""): the admin game page shows the game's cover.
     * Sends: GET /admin/games/7 as ADMIN; the game's slug is frost-harbor, its stored cover
     * /covers/frost-harbor.jpg.
     * Expects: 200; the model attribute adminCover equals CoverResolver.cover(slug, stored cover);
     * an img tag with that src and alt="".
     */
    @Test
    void gamePage_showsTheCover() throws Exception {
        givenAdminAndGame();
        String expected = CoverResolver.cover(SLUG, STORED_COVER);

        String html = mockMvc.perform(get("/admin/games/7").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(model().attribute("adminCover", expected))
                .andReturn().getResponse().getContentAsString();

        Matcher image = Pattern.compile("<img[^>]*\\ssrc=\"" + Pattern.quote(expected) + "\"[^>]*>").matcher(html);
        assertTrue(image.find(), "an img with src " + expected + ": " + html);
        assertTrue(image.group().contains("alt=\"\""), "the cover is decorative (alt=\"\"): " + image.group());
    }

    /**
     * Rule AC-6 (spec.md "/admin/games/{id}": Archive (btn-outline-danger) and the delist form
     * (btn-danger) in div.gf-danger-zone with h3 "Danger zone"; Publish a normal button outside it).
     * Sends: GET /admin/games/7 as ADMIN.
     * Expects: 200; a div.gf-danger-zone whose content has an h3 "Danger zone", the ARCHIVED status
     * button (btn-outline-danger), and the form to /admin/games/7/delist with a btn-danger button;
     * the PUBLISHED button is on the page but not inside the danger zone; the delist confirmation
     * checkbox is still there.
     */
    @Test
    void gamePage_dangerZoneHoldsArchiveAndDelist_publishOutside() throws Exception {
        givenAdminAndGame();

        String html = page("/admin/games/7");

        String zone = dangerZone(html);
        assertTrue(Pattern.compile("<h3[^>]*>\\s*Danger zone\\s*</h3>").matcher(zone).find(),
                "the danger zone has the h3 Danger zone: " + zone);
        assertTrue(zone.contains("value=\"ARCHIVED\""), "Archive is in the danger zone: " + zone);
        assertTrue(zone.contains("action=\"/admin/games/7/delist\""), "Delist is in the danger zone: " + zone);
        assertTrue(zone.contains("name=\"confirm\""), "the delist confirmation box stays");
        assertTrue(Pattern.compile("class=\"[^\"]*\\bbtn-outline-danger\\b").matcher(zone).find(),
                "Archive is an outline danger button: " + zone);
        assertTrue(Pattern.compile("class=\"[^\"]*\\bbtn-danger\\b").matcher(zone).find(),
                "Delist is a danger button: " + zone);

        assertTrue(html.contains("value=\"PUBLISHED\""), "Publish is on the page");
        assertFalse(zone.contains("value=\"PUBLISHED\""), "Publish is not in the danger zone");
    }

    // ------------------------------------------------------------------ helpers

    /** Makes me("T") an administrator and Catalog answer the example game for id 7. */
    private void givenAdminAndGame() {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));
        when(catalogClient.adminGetGame("T", 7L)).thenReturn(FROST_HARBOR);
    }

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /** Sends GET path with gf_token=T as a browser would, expects 200 and returns the HTML. */
    private String page(String path) throws Exception {
        return mockMvc.perform(get(path).cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * Finds the div whose class list has gf-danger-zone and returns it up to its own closing tag,
     * counting nested divs (the delist form has a div of its own).
     */
    private static String dangerZone(String html) {
        Matcher open = Pattern.compile("<div[^>]*class=\"([^\"]*\\s)?gf-danger-zone(\\s[^\"]*)?\"[^>]*>").matcher(html);
        assertTrue(open.find(), "no div.gf-danger-zone: " + html);
        int depth = 1;
        int position = open.end();
        // Walk forward one div tag at a time until the danger zone's own </div>.
        while (depth > 0) {
            int nextOpen = html.indexOf("<div", position);
            int nextClose = html.indexOf("</div>", position);
            assertTrue(nextClose >= 0, "the danger zone is never closed");
            if (nextOpen >= 0 && nextOpen < nextClose) {
                depth++;
                position = nextOpen + "<div".length();
            } else {
                depth--;
                position = nextClose + "</div>".length();
            }
        }
        return html.substring(open.start(), position);
    }

    /** @return the words of the tag's class attribute, or an empty list when it has none */
    private static List<String> classesOf(String tag) {
        String value = attribute(CLASS_VALUE, tag);
        List<String> classes = new ArrayList<>();
        if (value == null) {
            return classes;
        }
        for (String word : value.trim().split("\\s+")) {
            classes.add(word);
        }
        return classes;
    }

    /** @return group 1 of the first match of the pattern in the tag, or null */
    private static String attribute(Pattern pattern, String tag) {
        Matcher matcher = pattern.matcher(tag);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /** @return how many times the text appears in the page */
    private static int count(String html, String text) {
        int found = 0;
        int at = html.indexOf(text);
        while (at >= 0) {
            found++;
            at = html.indexOf(text, at + text.length());
        }
        return found;
    }
}
