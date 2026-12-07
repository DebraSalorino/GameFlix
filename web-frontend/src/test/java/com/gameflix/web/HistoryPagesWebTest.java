package com.gameflix.web;

import com.gameflix.web.dto.PlayedGame;
import com.gameflix.web.dto.ProfileInfo;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered play history page and the "History" navigation link (run 14-play-history,
 * spec.md AC-5; idea.md "Behavior" 6; docs/SPEC-R2.md sections 6.3, 8.2 and 8.4).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the history page controller, the error
 * advice (which adds {@code signedIn} and {@code currentProfile} to every page), the profile
 * check, both interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the
 * three service clients. It sends requests through MockMvc and reads the HTML. No server, network
 * or service.
 */
// @WebMvcTest(HistoryPageController.class): start only the web layer, with this one controller.
@WebMvcTest(HistoryPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class HistoryPagesWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");

    // A game played twice that is still available, and one whose game has left the catalog.
    private static final PlayedGame EMBER = new PlayedGame(5L, "Ember Wastes Run", "https://placehold.co/400x225",
            Instant.parse("2026-12-08T12:00:00Z"), 2, true);
    private static final PlayedGame GONE = new PlayedGame(6L, "Gone Game", "https://placehold.co/400x225",
            Instant.parse("2026-12-01T09:30:00Z"), 3, false);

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
    HistoryPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-5: the page lists each played game with "Last played" and "Played {n} times"; an
     * unavailable one says "No longer available"; an available one links to its page; landmarks
     * and no JavaScript.
     * Sends: GET /history with gf_token=T; profile 40 selected; listHistory returns Ember (2
     * plays, available) and Gone Game (3 plays, unavailable).
     * Expects: 200; "History"; both titles; "Last played"; "Played 2 times" and "Played 3 times";
     * "No longer available"; href="/games/5"; header, main, footer; no "<script".
     */
    @Test
    void history_rendersEachGame() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(EMBER, GONE));

        String html = page();

        assertTrue(html.contains("History"), "heading missing: " + html);
        assertTrue(html.contains("Ember Wastes Run"), "available title missing");
        assertTrue(html.contains("Gone Game"), "unavailable title missing");
        assertTrue(html.contains("Last played"), "last played date missing");
        assertTrue(html.contains("Played 2 times"), "play count missing: " + html);
        assertTrue(html.contains("Played 3 times"), "play count of the unavailable game missing");
        assertTrue(html.contains("No longer available"), "unavailable marker missing");
        assertTrue(html.contains("href=\"/games/5\""), "an available game links to its page");
        assertLandmarks(html);
    }

    /**
     * Rule AC-5: an available game is not marked as gone.
     * Sends: GET /history with gf_token=T; profile 40; listHistory returns only Ember.
     * Expects: 200; "Ember Wastes Run"; no "No longer available".
     */
    @Test
    void history_availableGameIsNotMarked() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(EMBER));

        String html = page();

        assertTrue(html.contains("Ember Wastes Run"), "title missing");
        assertFalse(html.contains("No longer available"), "an available game is not marked: " + html);
    }

    /**
     * Rule AC-5: an unavailable game's title is not a link to its (gone) page.
     * Sends: GET /history with gf_token=T; profile 40; listHistory returns only Gone Game.
     * Expects: 200; "Gone Game"; no href="/games/6".
     */
    @Test
    void history_unavailableGameIsNotLinked() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(GONE));

        String html = page();

        assertTrue(html.contains("Gone Game"), "title missing");
        assertFalse(html.contains("href=\"/games/6\""), "a game that left is not linked: " + html);
    }

    /**
     * Rule AC-5: with nothing played the page shows an empty state.
     * Sends: GET /history with gf_token=T; profile 40; listHistory returns an empty list.
     * Expects: 200; "Nothing played yet."; the landmarks; no "<script".
     */
    @Test
    void history_emptyState() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());

        String html = page();

        assertTrue(html.contains("Nothing played yet."), "empty state missing: " + html);
        assertLandmarks(html);
    }

    /**
     * Rule AC-5 (SPEC-R2 8.4): without a selected profile the page redirects to the picker.
     * Sends: GET /history with gf_token=T; me says selectedProfileId null.
     * Expects: a redirect to /profiles; listHistory never called.
     */
    @Test
    void history_withoutProfile_redirectsToPicker() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));

        mockMvc.perform(get("/history").cookie(new Cookie("gf_token", "T")).accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/profiles"));

        verify(catalogClient, never()).listHistory(anyString());
    }

    /**
     * Rule AC-5: the navigation has a "History" link when signed in.
     * Sends: GET /history with gf_token=T; profile 40; nothing played.
     * Expects: the header contains href="/history" and the word "History".
     */
    @Test
    void navigation_hasHistoryLink() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());

        String header = header(page());

        assertTrue(header.contains("href=\"/history\""), "History link missing from the navigation: " + header);
        assertTrue(header.contains("History"), "History link text missing: " + header);
    }

    // ------------------------------------------------------------------ helpers

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
    }

    /**
     * Sends GET /history with gf_token=T as a browser would, expects 200 and returns the HTML.
     */
    private String page() throws Exception {
        return mockMvc.perform(get("/history")
                        .cookie(new Cookie("gf_token", "T"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return the part of the page from "<header" to "</header>" */
    private static String header(String html) {
        int start = html.indexOf("<header");
        int end = html.indexOf("</header>");
        assertTrue(start >= 0 && end > start, "header landmark missing");
        return html.substring(start, end);
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the history page");
    }
}
