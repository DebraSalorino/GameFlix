package com.gameflix.web;

import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Game images on the pages go through {@link CoverResolver} and have the alt text
 * "&lt;title&gt; cover" (run 32-cover-art, spec.md contract "Pages" and AC-7; idea.md
 * Constraints, "Images need alt text").
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link PopularOnHomeWebTest}, with the
 * catalog page controller and also {@link CoverResolver}, because the templates call it as
 * {@code ${@coverResolver.cover(...)}}. The test classpath holds
 * {@code static/covers/fixture-cover.jpg}, so the resolver finds a file for the slug
 * "fixture-cover". Mockito stand-ins for the three service clients; every request is signed out.
 * The last test reads the template files from disk. No server, network or service.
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
class CoverImagesWebTest {

    // Maven runs tests from web-frontend/, so this is the module's template folder.
    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    // A th:src that hands a game's stored coverImage straight to the browser, e.g. ${game.coverImage}.
    private static final Pattern DIRECT_COVER_SRC = Pattern.compile("th:src=\"\\$\\{[a-z]+\\.coverImage\\}\"");

    // An <img> start tag.
    private static final Pattern IMG = Pattern.compile("<img\\b[^>]*>");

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
    CoverImagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-7 (contract "Pages": every game image uses CoverResolver; alt is the title plus " cover").
     * Sends: GET /?q=fixture signed out; searchGames returns one game, slug "fixture-cover",
     * coverImage "/covers/fixture-cover.jpg", title "Fixture Cover Quest".
     * Expects: 200; an img with src="/covers/fixture-cover.jpg" and alt="Fixture Cover Quest cover".
     */
    @Test
    void catalogGrid_coverFromResolver_withTitleAlt() throws Exception {
        givenSearchReturns(game(5L, "Fixture Cover Quest", "fixture-cover", "/covers/fixture-cover.jpg"));

        String html = page("/?q=fixture");

        assertTrue(hasImg(html, "/covers/fixture-cover.jpg", "Fixture Cover Quest cover"),
                "no <img src=\"/covers/fixture-cover.jpg\" alt=\"Fixture Cover Quest cover\">: " + html);
    }

    /**
     * Rule AC-7 (contract "Pages" and "CoverResolver": a game with no cover file gets the generated one).
     * Sends: GET /?q=ember signed out; searchGames returns one game, slug "no-such-cover-game",
     * coverImage null, title "Ember Wastes Run".
     * Expects: 200; an img with src="/covers/generated/no-such-cover-game.svg" and
     * alt="Ember Wastes Run cover".
     */
    @Test
    void catalogGrid_noCoverFile_showsGeneratedCover() throws Exception {
        givenSearchReturns(game(6L, "Ember Wastes Run", "no-such-cover-game", null));

        String html = page("/?q=ember");

        assertTrue(hasImg(html, "/covers/generated/no-such-cover-game.svg", "Ember Wastes Run cover"),
                "no generated cover with the title alt: " + html);
    }

    /**
     * Rule AC-7 (contract "CoverResolver": an https:// coverImage is used as given).
     * Sends: GET /?q=tide signed out; searchGames returns one game, slug "tidebound", coverImage
     * "https://example.test/a.png", title "Tidebound".
     * Expects: 200; an img with src="https://example.test/a.png" and alt="Tidebound cover".
     */
    @Test
    void catalogGrid_httpsCover_isUsedAsGiven() throws Exception {
        givenSearchReturns(game(7L, "Tidebound", "tidebound", "https://example.test/a.png"));

        String html = page("/?q=tide");

        assertTrue(hasImg(html, "https://example.test/a.png", "Tidebound cover"),
                "the https cover should be used as given: " + html);
    }

    /**
     * Rule AC-7 (contract "Pages": no template hands coverImage straight to th:src any more).
     * Sends: nothing; reads every .html file under src/main/resources/templates.
     * Expects: no file contains th:src="${x.coverImage}" for any lower-case variable x (game,
     * entry, p and so on).
     */
    @Test
    void noTemplate_usesCoverImageDirectly() throws IOException {
        // Files.walk lists the folder and its subfolders; try-with-resources closes the listing.
        List<Path> all;
        try (Stream<Path> walk = Files.walk(TEMPLATES)) {
            all = walk.toList();
        }
        List<Path> templates = new ArrayList<>();
        for (Path path : all) {
            if (path.toString().endsWith(".html")) {
                templates.add(path);
            }
        }
        assertFalse(templates.isEmpty(), "no templates found under " + TEMPLATES.toAbsolutePath());

        List<String> offenders = new ArrayList<>();
        for (Path template : templates) {
            Matcher matcher = DIRECT_COVER_SRC.matcher(Files.readString(template));
            while (matcher.find()) {
                offenders.add(template + ": " + matcher.group());
            }
        }
        assertTrue(offenders.isEmpty(), "templates still use coverImage directly: " + offenders);
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs the catalog search to return exactly this one game. */
    private void givenSearchReturns(GameSummary game) {
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(game), 0, 12, 1, 1));
    }

    /** Sends GET {@code url} signed out as a browser would, expects 200 and returns the HTML. */
    private String page(String url) throws Exception {
        return mockMvc.perform(get(url).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);
    }

    /**
     * @param html some HTML
     * @param src  the expected src
     * @param alt  the expected alt
     * @return true when one img tag has both
     */
    private static boolean hasImg(String html, String src, String alt) {
        Matcher matcher = IMG.matcher(html);
        while (matcher.find()) {
            String tag = matcher.group();
            if (tag.contains("src=\"" + src + "\"") && tag.contains("alt=\"" + alt + "\"")) {
                return true;
            }
        }
        return false;
    }

    /** @return a tier-1 catalog card with the given slug and coverImage */
    private static GameSummary game(Long gameId, String title, String slug, String coverImage) {
        return new GameSummary(gameId, title, "Short.", coverImage, List.of("Action"), 1, false, slug, null);
    }
}
