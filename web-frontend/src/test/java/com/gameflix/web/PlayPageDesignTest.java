package com.gameflix.web;

import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.StartedSession;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The redesigned playing page of run 36-account-and-plans (spec.md AC-7 and "Play page"; idea.md
 * "Done when" 3; docs/SPEC-R2.md section 8.5): a narrow panel with the game's cover, "Now
 * playing", the start time and End session, while the heartbeat script and the ids it reads stay
 * exactly as run 18 made them.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link SessionsPagesWebTest} but with
 * only {@link SubscriptionPageController}, which now also asks {@link CatalogClient} for the
 * game's cover. Mockito stand-ins for the three service clients. No server, network or service.
 */
// @WebMvcTest(SubscriptionPageController.class): start only the web layer, with this one controller.
@WebMvcTest(SubscriptionPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class PlayPageDesignTest {

    private static final Instant STARTED = Instant.parse("2026-12-08T12:00:00Z");

    // The game being played, as Catalog's detail call answers it.
    private static final GameDetail EMBER = new GameDetail(5L, "Ember Wastes Run", "Short.", "https://placehold.co/400x225",
            List.of("Action"), 1, false, "Long.", "Publisher", "Developer", null, List.of("US"), null, null);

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
    PlayPageDesignTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 36, AC-7 (idea.md "Done when" 3; spec.md "Play page"). Rule: the granted page is a
     * {@code main.gf-narrow} with a gf-panel holding the cover (from catalogClient.getGame), "Now
     * playing {title}", "Started {HH:mm} UTC", End session, and the unchanged heartbeat parts.
     * Sends: POST /play/5 with gf_token=T and a Chrome User-Agent; session 11 granted at
     * 2026-12-08T12:00Z with a 60-second interval; getGame(5) answers Ember.
     * Expects: 200; main has class gf-narrow; an element with class gf-panel inside main; an img in
     * main whose src is Ember's coverUrl(); "Now playing Ember Wastes Run"; "Started 12:00 UTC";
     * "End session"; id="heartbeat-status" with role="status"; {@code <script src="/js/heartbeat.js"}
     * with data-session-id="11" and data-interval-seconds="60".
     */
    @Test
    void granted_showsCoverAndKeepsHeartbeat() throws Exception {
        givenGrantedSession();
        when(catalogClient.getGame(5L)).thenReturn(EMBER);

        String html = playPage();
        String main = mainOf(html);

        String mainTag = main.substring(0, main.indexOf('>') + 1);
        assertTrue(mainTag.contains("gf-narrow"), "main needs gf-narrow: " + mainTag);
        assertTrue(main.contains("gf-panel"), "the page needs a gf-panel: " + main);
        String image = firstTag(main, "<img\\b[^>]*>");
        assertTrue(image != null, "the cover image is missing: " + main);
        assertTrue(image.contains("src=\"" + EMBER.coverUrl() + "\""), "the cover must be the game's coverUrl(): " + image);
        assertTrue(main.contains("Now playing Ember Wastes Run"), "\"Now playing\" missing: " + main);
        assertTrue(main.contains("Started 12:00 UTC"), "start time missing: " + main);
        assertHeartbeatKept(main);
    }

    /**
     * Run 36, AC-7 (spec.md "Play page": "null when that call fails; then no image"). Rule: when
     * Catalog cannot be reached for the cover, the page still renders, without an image, and the
     * session and heartbeat parts are unchanged.
     * Sends: POST /play/5 with gf_token=T; session 11 granted; getGame(5) throws
     * ResourceAccessException (connection refused).
     * Expects: 200; no {@code <img} inside main; "Now playing Ember Wastes Run"; "End session";
     * the heartbeat status element and script with their data attributes.
     */
    @Test
    void granted_catalogDown_noCoverButStillPlaying() throws Exception {
        givenGrantedSession();
        when(catalogClient.getGame(5L)).thenThrow(new ResourceAccessException("Connection refused"));

        String html = playPage();
        String main = mainOf(html);

        assertFalse(main.contains("<img"), "no image when the cover cannot be fetched: " + main);
        assertTrue(main.contains("Now playing Ember Wastes Run"), "\"Now playing\" missing: " + main);
        assertHeartbeatKept(main);
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs Subscription to grant session 11 for game 5, started at 12:00 UTC, heartbeat 60 s. */
    private void givenGrantedSession() {
        when(subscriptionClient.startSession(eq("T"), eq(5L), anyString()))
                .thenReturn(new StartedSession(11L, 5L, "Ember Wastes Run", STARTED, 60));
    }

    /** Sends POST /play/5 with gf_token=T as Chrome on a Mac, expects 200 and returns the HTML. */
    private String playPage() throws Exception {
        return mockMvc.perform(post("/play/5")
                        .cookie(new Cookie("gf_token", "T"))
                        .header(HttpHeaders.USER_AGENT, PlayHeartbeatTest.CHROME_MAC)
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return the page from "<main" to "</main>" */
    private static String mainOf(String html) {
        int start = html.indexOf("<main");
        int end = html.indexOf("</main>");
        assertTrue(start >= 0 && end > start, "main landmark missing: " + html);
        return html.substring(start, end);
    }

    /** @return the first match of the regular expression, or null */
    private static String firstTag(String html, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(html);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }

    /** Checks End session and the heartbeat parts that heartbeat.js reads (run 18). */
    private static void assertHeartbeatKept(String main) {
        assertTrue(main.contains("End session"), "\"End session\" missing");
        String statusElement = firstTag(main, "<[a-z]+\\b[^>]*id=\"heartbeat-status\"[^>]*>");
        assertTrue(statusElement != null, "id=\"heartbeat-status\" missing: " + main);
        assertTrue(statusElement.contains("role=\"status\""), "status element needs role=\"status\": " + statusElement);
        assertTrue(main.contains("<script src=\"/js/heartbeat.js\""), "heartbeat script tag missing: " + main);
        String script = firstTag(main, "<script\\b[^>]*src=\"/js/heartbeat.js\"[^>]*>");
        assertTrue(script.contains("data-session-id=\"11\""), "data-session-id missing: " + script);
        assertTrue(script.contains("data-interval-seconds=\"60\""), "data-interval-seconds missing: " + script);
    }
}
