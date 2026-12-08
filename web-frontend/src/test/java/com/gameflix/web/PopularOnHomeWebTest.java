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
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Popular on GameFlix" under the catalog's no-results state (run 14-play-history, spec.md AC-5;
 * idea.md "Behavior" 6 and "Done when" 5; docs/SPEC-R2.md sections 6.3 and 8.2; REQ-CAT-019).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the catalog page controller, the error
 * advice, the profile check, both interceptors and their registration, and Thymeleaf, with
 * Mockito stand-ins for the three service clients. It sends requests through MockMvc and reads
 * the HTML. No server, network or service. Every request is signed out.
 */
// @WebMvcTest(CatalogPageController.class): start only the web layer, with this one controller.
@WebMvcTest(CatalogPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class PopularOnHomeWebTest {

    // The search page Catalog returns for "xyz": no games at all.
    private static final GamePage NO_GAMES = new GamePage(List.of(), 0, 12, 0, 0);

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
    PopularOnHomeWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-5 (idea.md "Done when" 5): a search with no results shows "Popular on GameFlix"
     * with links to the popular games.
     * Sends: GET /?q=xyz signed out; searchGames returns no games; popularGames returns Ember (5)
     * and Tidebound (6).
     * Expects: 200; "No games matched"; "Popular on GameFlix"; both titles; href="/games/5" and
     * href="/games/6".
     */
    @Test
    void noResults_showsPopularGames() throws Exception {
        when(catalogClient.searchGames(any(), any(), any(), any(), any())).thenReturn(NO_GAMES);
        when(catalogClient.popularGames()).thenReturn(List.of(
                summary(5L, "Ember Wastes Run"), summary(6L, "Tidebound")));

        String html = page("/?q=xyz");

        assertTrue(html.contains("No games matched"), "no-results state missing: " + html);
        assertTrue(html.contains("Popular on GameFlix"), "popular heading missing: " + html);
        assertTrue(html.contains("Ember Wastes Run"), "first popular title missing");
        assertTrue(html.contains("Tidebound"), "second popular title missing");
        assertTrue(html.contains("href=\"/games/5\""), "link to game 5 missing");
        assertTrue(html.contains("href=\"/games/6\""), "link to game 6 missing");
        assertFalse(html.contains("<script"), "no JavaScript on the catalog page");
    }

    /**
     * Rule (spec.md contract, Catalog home: any RestClientException → empty list): if the popular
     * list cannot be fetched, the no-results page still renders, just without the section.
     * Sends: GET /?q=xyz signed out; searchGames returns no games; popularGames throws
     * ResourceAccessException.
     * Expects: 200; "No games matched"; no "Popular on GameFlix".
     */
    @Test
    void noResults_popularFails_pageStillRenders() throws Exception {
        when(catalogClient.searchGames(any(), any(), any(), any(), any())).thenReturn(NO_GAMES);
        when(catalogClient.popularGames()).thenThrow(new ResourceAccessException("Catalog down"));

        String html = page("/?q=xyz");

        assertTrue(html.contains("No games matched"), "no-results state missing: " + html);
        assertFalse(html.contains("Popular on GameFlix"), "no popular section without data: " + html);
    }

    /**
     * Rule (spec.md contract, "when the page has no games"): a search with results does not ask
     * for the popular list.
     * Sends: GET /?q=ember signed out; searchGames returns Ember.
     * Expects: 200; "Ember Wastes Run"; no "Popular on GameFlix"; popularGames never called.
     */
    @Test
    void withResults_doesNotAskForPopular() throws Exception {
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(summary(5L, "Ember Wastes Run")), 0, 12, 1, 1));

        String html = page("/?q=ember");

        assertTrue(html.contains("Ember Wastes Run"), "result missing");
        assertFalse(html.contains("Popular on GameFlix"), "no popular section when games were found");
        verify(catalogClient, never()).popularGames();
    }

    // ------------------------------------------------------------------ helpers

    /** Sends GET {@code url} signed out as a browser would, expects 200 and returns the HTML. */
    private String page(String url) throws Exception {
        return mockMvc.perform(get(url).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return a tier-1 catalog card */
    private static GameSummary summary(Long gameId, String title) {
        return new GameSummary(gameId, title, "Short.", "https://placehold.co/400x225", List.of("Action"), 1, false, null, null);
    }
}
