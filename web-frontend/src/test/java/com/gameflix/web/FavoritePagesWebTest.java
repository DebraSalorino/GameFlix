package com.gameflix.web;

import com.gameflix.web.dto.FavoriteGame;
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
 * The rendered favorites page and the "Favorites" navigation link (run 13-favorites, spec.md
 * AC-3 and AC-4; idea.md "Behavior" 7; docs/SPEC-R2.md sections 6.2, 8.2 and 8.4).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the favorites page controller, the error
 * advice (which adds {@code signedIn} and {@code currentProfile} to every page), the profile
 * check, both interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the
 * three service clients. It sends requests through MockMvc and reads the HTML. No server, network
 * or service.
 */
// @WebMvcTest(FavoritePageController.class): start only the web layer, with this one controller.
@WebMvcTest(FavoritePageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class FavoritePagesWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");

    // An available favorite and one whose game has left the catalog.
    private static final FavoriteGame EMBER = new FavoriteGame(5L, "Ember Wastes Run", "Short.",
            "https://placehold.co/400x225", List.of("Action"), 1, false, true);
    private static final FavoriteGame GONE = new FavoriteGame(6L, "Gone Game", "Short.",
            "https://placehold.co/400x225", List.of("Puzzle"), 2, false, false);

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
    FavoritePagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-3: the page lists each favorite; an unavailable one says "No longer available";
     * each has a Remove form; the page has its landmarks and no JavaScript.
     * Sends: GET /favorites with gf_token=T; profile 40 selected; listFavorites returns Ember
     * (available) and Gone Game (unavailable).
     * Expects: 200; "Favorites"; both titles; "No longer available"; POST forms to
     * /favorites/5/remove and /favorites/6/remove; a link to /games/5; header, main, footer; no "<script".
     */
    @Test
    void favorites_rendersEachGame() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER, GONE));

        String html = page();

        assertTrue(html.contains("Favorites"), "heading missing: " + html);
        assertTrue(html.contains("Ember Wastes Run"), "available title missing");
        assertTrue(html.contains("Gone Game"), "unavailable title missing");
        assertTrue(html.contains("No longer available"), "unavailable marker missing");
        assertTrue(html.contains("action=\"/favorites/5/remove\""), "Remove form for game 5 missing");
        assertTrue(html.contains("action=\"/favorites/6/remove\""), "Remove form for game 6 missing");
        assertTrue(html.contains("href=\"/games/5\""), "an available game links to its page");
        assertTrue(html.toLowerCase().contains("method=\"post\""), "Remove must be a POST form");
        assertLandmarks(html);
    }

    /**
     * Rule AC-3: an available favorite is not marked as gone.
     * Sends: GET /favorites with gf_token=T; profile 40; listFavorites returns only Ember.
     * Expects: 200; "Ember Wastes Run"; no "No longer available".
     */
    @Test
    void favorites_availableGameIsNotMarked() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER));

        String html = page();

        assertTrue(html.contains("Ember Wastes Run"), "title missing");
        assertFalse(html.contains("No longer available"), "an available game is not marked: " + html);
    }

    /**
     * Rule AC-3: with no favorites the page shows an empty state.
     * Sends: GET /favorites with gf_token=T; profile 40; listFavorites returns an empty list.
     * Expects: 200; "No favorites yet."; the landmarks; no "<script".
     */
    @Test
    void favorites_emptyState() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of());

        String html = page();

        assertTrue(html.contains("No favorites yet."), "empty state missing: " + html);
        assertLandmarks(html);
    }

    /**
     * Rule AC-3 (SPEC-R2 8.4): without a selected profile the page redirects to the picker.
     * Sends: GET /favorites with gf_token=T; me says selectedProfileId null.
     * Expects: a redirect to /profiles; listFavorites never called.
     */
    @Test
    void favorites_withoutProfile_redirectsToPicker() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));

        mockMvc.perform(get("/favorites").cookie(new Cookie("gf_token", "T")).accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/profiles"));

        verify(catalogClient, never()).listFavorites(anyString());
    }

    /**
     * Rule AC-4: the navigation has a "Favorites" link when signed in.
     * Sends: GET /favorites with gf_token=T; profile 40; no favorites.
     * Expects: the header contains href="/favorites" and the word "Favorites".
     */
    @Test
    void navigation_hasFavoritesLink() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of());

        String header = header(page());

        assertTrue(header.contains("href=\"/favorites\""), "Favorites link missing from the navigation: " + header);
        assertTrue(header.contains("Favorites"), "Favorites link text missing: " + header);
    }

    // ------------------------------------------------------------------ helpers

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
    }

    /**
     * Sends GET /favorites with gf_token=T as a browser would, expects 200 and returns the HTML.
     */
    private String page() throws Exception {
        return mockMvc.perform(get("/favorites")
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
        assertFalse(html.contains("<script"), "no JavaScript on the favorites page");
    }
}
