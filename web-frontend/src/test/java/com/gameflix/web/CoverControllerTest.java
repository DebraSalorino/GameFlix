package com.gameflix.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The generated cover, {@code GET /covers/generated/{slug}.svg} (run 32-cover-art, spec.md
 * contract "Generated cover" and AC-3; idea.md "Done when" 3; docs/design/DESIGN.md "Covers").
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link TopBarWebTest} but with only
 * {@link CoverController}. It starts the interceptors, the error advice and the profile check, so
 * the request goes through the same chain as in the running app, with Mockito stand-ins for the
 * three service clients. Every request is signed out (the cover needs no sign-in). No server,
 * network or service.
 */
// @WebMvcTest(CoverController.class): start only the web layer, with this one controller.
@WebMvcTest(CoverController.class)
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class CoverControllerTest {

    // Catalog's seed file; Maven runs tests from web-frontend/, so the path goes up one folder.
    private static final Path SEED = Path.of("../catalog-service/src/main/resources/seed/games.json");

    // A "slug" field of the seed file and its value.
    private static final Pattern SLUG = Pattern.compile("\"slug\"\\s*:\\s*\"([^\"]+)\"");

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptors and controllers.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    CoverControllerTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-3 (contract: the picture is chosen from the slug, so a game always gets the same one).
     * Sends: GET /covers/generated/ember-wastes-run.svg twice, signed out.
     * Expects: 200 both times, with identical bodies.
     */
    @Test
    void sameSlug_givesIdenticalSvg() throws Exception {
        String first = svg("ember-wastes-run");
        String second = svg("ember-wastes-run");

        assertEquals(first, second, "the same slug must give the same SVG");
    }

    /**
     * Rule AC-3 (contract: palette and layout depend on the slug).
     * Sends: GET /covers/generated/ember-wastes-run.svg and /covers/generated/nebula-courier.svg.
     * Expects: 200 both times, with different bodies.
     */
    @Test
    void differentSlugs_giveDifferentSvgs() throws Exception {
        assertNotEquals(svg("ember-wastes-run"), svg("nebula-courier"), "two slugs gave the same SVG");
    }

    /**
     * Rule AC-3 (contract: a 600 by 800 SVG of flat shapes, no text, and the slug never appears).
     * Sends: GET /covers/generated/ember-wastes-run.svg.
     * Expects: 200; the body has an svg element with viewBox="0 0 600 800"; no "&lt;text"; no
     * "ember-wastes-run" anywhere.
     */
    @Test
    void svg_hasViewBox_noText_noSlug() throws Exception {
        String body = svg("ember-wastes-run");

        assertTrue(body.contains("<svg"), "not an SVG: " + body);
        assertTrue(body.contains("viewBox=\"0 0 600 800\""), "viewBox must be 0 0 600 800: " + body);
        assertFalse(body.contains("<text"), "the cover must have no text element: " + body);
        assertFalse(body.contains("ember-wastes-run"), "the slug must not appear in the SVG: " + body);
    }

    /**
     * Rule AC-3 (contract: image/svg+xml and Cache-Control: public, max-age=86400).
     * Sends: GET /covers/generated/ember-wastes-run.svg, signed out.
     * Expects: 200; Content-Type starting with image/svg+xml; Cache-Control exactly
     * "public, max-age=86400".
     */
    @Test
    void svg_hasContentTypeAndCacheHeader() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/covers/generated/ember-wastes-run.svg"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        String contentType = response.getContentType();
        assertNotNull(contentType, "no Content-Type");
        assertTrue(contentType.startsWith("image/svg+xml"), "Content-Type was " + contentType);
        assertEquals("public, max-age=86400", response.getHeader("Cache-Control"));
    }

    /**
     * Rule AC-3 (contract: a slug that does not match [a-z0-9-]{1,80} → 404).
     * Sends: GET /covers/generated/Bad_Slug.svg.
     * Expects: 404.
     */
    @Test
    void badSlug_isNotFound() throws Exception {
        mockMvc.perform(get("/covers/generated/Bad_Slug.svg").accept(MediaType.ALL))
                .andExpect(status().isNotFound());
    }

    /**
     * Rule AC-3 (contract: the slug is at most 80 characters).
     * Sends: GET /covers/generated/ with a slug of 81 letters "a".
     * Expects: 404.
     */
    @Test
    void slugOver80Characters_isNotFound() throws Exception {
        String longSlug = "a".repeat(81);

        mockMvc.perform(get("/covers/generated/" + longSlug + ".svg").accept(MediaType.ALL))
                .andExpect(status().isNotFound());
    }

    /**
     * Rule AC-3 (contract: eight palettes and four layouts, so the 100 games do not all look alike).
     * Palettes and layouts are inside the controller, so the test observes their effect: over the
     * 100 slugs of seed/games.json, at least 8 different SVG bodies come back (one per palette at
     * least), and none contains its slug or a text element. Why 8 and not more: with the moduli 8
     * and 4, floorMod(h, 4) is floorMod(h, 8) mod 4, so a controller that follows the contract
     * literally has exactly 8 palette and layout pairs.
     * Sends: GET /covers/generated/{slug}.svg for each of the 100 seed slugs.
     * Expects: 200 each time; 100 slugs read; at least 8 distinct bodies.
     */
    @Test
    void seedSlugs_giveVariedCovers() throws Exception {
        List<String> slugs = seedSlugs();
        assertEquals(100, slugs.size(), "seed/games.json should hold 100 slugs");

        Set<String> bodies = new HashSet<>();
        for (String slug : slugs) {
            String body = svg(slug);
            assertFalse(body.contains(slug), "the slug appears in its SVG: " + slug);
            assertFalse(body.contains("<text"), "the SVG for " + slug + " has a text element");
            bodies.add(body);
        }
        assertTrue(bodies.size() >= 8, "only " + bodies.size() + " different covers over 100 slugs");
    }

    /**
     * Rule AC-3 (contract: palettes and layouts are chosen by Math.floorMod(slug.hashCode(), n)).
     * This is a sanity check of the data, not of the controller: it proves that over the 100 seed
     * slugs that formula reaches every one of the 8 palette numbers and every one of the 4 layout
     * numbers, so a controller that follows the contract uses all eight palettes and all four layouts.
     * Sends: nothing; reads seed/games.json.
     * Expects: floorMod(hashCode, 8) takes all values 0 to 7, and floorMod(hashCode, 4) all values 0 to 3.
     */
    @Test
    void seedSlugs_reachEveryPaletteAndLayoutNumber() throws IOException {
        Set<Integer> palettes = new HashSet<>();
        Set<Integer> layouts = new HashSet<>();
        for (String slug : seedSlugs()) {
            palettes.add(Math.floorMod(slug.hashCode(), 8));
            layouts.add(Math.floorMod(slug.hashCode(), 4));
        }

        assertEquals(8, palettes.size(), "palette numbers reached: " + palettes);
        assertEquals(4, layouts.size(), "layout numbers reached: " + layouts);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Fetches one generated cover signed out and expects 200.
     *
     * @param slug the game's slug
     * @return the SVG text
     */
    private String svg(String slug) throws Exception {
        return mockMvc.perform(get("/covers/generated/" + slug + ".svg"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);
    }

    /**
     * @return every slug in Catalog's seed file, in file order
     */
    private static List<String> seedSlugs() throws IOException {
        assertTrue(Files.exists(SEED), SEED.toAbsolutePath() + " is missing");
        String json = Files.readString(SEED);
        List<String> slugs = new ArrayList<>();
        Matcher matcher = SLUG.matcher(json);
        while (matcher.find()) {
            slugs.add(matcher.group(1));
        }
        return slugs;
    }
}
