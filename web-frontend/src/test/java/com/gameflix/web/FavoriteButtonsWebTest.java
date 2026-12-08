package com.gameflix.web;

import com.gameflix.web.dto.FavoriteGame;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The favorite buttons on the catalog cards and the game page (run 13-favorites, spec.md AC-4;
 * idea.md "Behavior" 7; docs/SPEC-R2.md sections 6.2 and 8.2).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the catalog page controller, the error
 * advice, the profile check, both interceptors and their registration, and Thymeleaf, with
 * Mockito stand-ins for the three service clients. It sends requests through MockMvc and reads
 * the HTML. No server, network or service.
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
class FavoriteButtonsWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");

    // Game 5 is a favorite of the selected profile in the signed-in tests; game 6 is not.
    private static final FavoriteGame EMBER_FAVORITE = new FavoriteGame(5L, "Ember Wastes Run", "Short.",
            "https://placehold.co/400x225", List.of("Action"), 1, false, true);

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
    FavoriteButtonsWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /** The home page always shows games 5 and 6 and one genre; game pages 5 and 6 exist. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void catalog() {
        GamePage games = new GamePage(List.of(summary(5L, "Ember Wastes Run"), summary(6L, "Tidebound")),
                0, 20, 2L, 1);
        when(catalogClient.searchGames(any(), any(), any(), any(), any())).thenReturn(games);
        when(catalogClient.listGenres()).thenReturn(List.of("Action"));
        when(catalogClient.getGame(5L)).thenReturn(detail(5L, "Ember Wastes Run"));
        when(catalogClient.getGame(6L)).thenReturn(detail(6L, "Tidebound"));
    }

    // ------------------------------------------------------------------ catalog cards

    /**
     * Rule AC-4: with a profile selected, a favorite's card offers "Remove from favorites" and
     * another card offers "Add to favorites", each as a POST form.
     * Sends: GET / with gf_token=T; profile 40 selected; listFavorites("T") returns game 5.
     * Expects: 200; a form action "/favorites/5/remove"; a form action "/favorites/6"; no add form
     * for game 5; the button texts.
     */
    @Test
    void home_withProfile_showsAddAndRemoveForms() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER_FAVORITE));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("action=\"/favorites/5/remove\""), "Remove form for game 5 missing: " + html);
        assertTrue(html.contains("action=\"/favorites/6\""), "Add form for game 6 missing: " + html);
        assertFalse(html.contains("action=\"/favorites/5\""), "game 5 is already a favorite: no Add form");
        assertFalse(html.contains("action=\"/favorites/6/remove\""), "game 6 is not a favorite: no Remove form");
        assertTrue(html.contains("Remove from favorites"), "Remove button text missing");
        assertTrue(html.contains("Add to favorites"), "Add button text missing");
    }

    /**
     * Rule AC-4: when Catalog says no profile is selected (409), the cards show no favorite forms.
     * Sends: GET / with gf_token=T; listFavorites("T") throws 409 "Choose a profile first".
     * Expects: 200; no form action starting with "/favorites/".
     */
    @Test
    void home_withoutProfile_showsNoFavoriteForms() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(catalogClient.listFavorites("T")).thenThrow(ProfilePagesTest.conflict("Choose a profile first"));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("action=\"/favorites/"), "no favorite forms without a profile: " + html);
    }

    /**
     * Run 13 review. Rule: if the favorites call fails (a 5xx or a timeout), the catalog still
     * shows, just without favorite buttons.
     * Sends: GET / signed in; listFavorites throws a ResourceAccessException.
     * Expects: 200; no form action starting with "/favorites/".
     */
    @Test
    void home_whenFavoritesFail_stillShowsTheCatalog() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(catalogClient.listFavorites("T")).thenThrow(new ResourceAccessException("down"));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("action=\"/favorites/"), "no favorite forms when the call fails: " + html);
    }

    /**
     * Rule AC-4: signed out, the cards show no favorite forms and Catalog is not asked.
     * Sends: GET / with no cookies.
     * Expects: 200; no form action starting with "/favorites/"; listFavorites never called.
     */
    @Test
    void home_signedOut_showsNoFavoriteForms() throws Exception {
        String html = page(get("/"));

        assertFalse(html.contains("action=\"/favorites/"), "no favorite forms when signed out: " + html);
        verify(catalogClient, never()).listFavorites(anyString());
    }

    // ------------------------------------------------------------------ game page

    /**
     * Rule AC-4: the game page of a favorite offers "Remove from favorites".
     * Sends: GET /games/5 with gf_token=T; profile 40; listFavorites("T") returns game 5.
     * Expects: 200; a form action "/favorites/5/remove"; no add form for game 5.
     */
    @Test
    void gamePage_ofFavorite_showsRemoveForm() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER_FAVORITE));

        String html = page(get("/games/5").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("action=\"/favorites/5/remove\""), "Remove form missing: " + html);
        assertFalse(html.contains("action=\"/favorites/5\""), "already a favorite: no Add form");
    }

    /**
     * Rule AC-4: the game page of another game offers "Add to favorites".
     * Sends: GET /games/6 with gf_token=T; profile 40; listFavorites("T") returns game 5 only.
     * Expects: 200; a form action "/favorites/6"; "Add to favorites".
     */
    @Test
    void gamePage_ofOtherGame_showsAddForm() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER_FAVORITE));

        String html = page(get("/games/6").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("action=\"/favorites/6\""), "Add form missing: " + html);
        assertTrue(html.contains("Add to favorites"), "Add button text missing");
    }

    /**
     * Rule AC-4: signed out, the game page shows no favorite form.
     * Sends: GET /games/5 with no cookies.
     * Expects: 200; no form action starting with "/favorites/".
     */
    @Test
    void gamePage_signedOut_showsNoFavoriteForm() throws Exception {
        String html = page(get("/games/5"));

        assertFalse(html.contains("action=\"/favorites/"), "no favorite forms when signed out: " + html);
    }

    // ------------------------------------------------------------------ helpers

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
    }

    /** Sends the request as a browser would, expects 200 and returns the HTML. */
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return a tier-1 catalog card */
    private static GameSummary summary(Long gameId, String title) {
        return new GameSummary(gameId, title, "Short.", "https://placehold.co/400x225", List.of("Action"), 1, false, null, null);
    }

    /** @return a visible tier-1 game with no scheduled tier change */
    private static GameDetail detail(Long gameId, String title) {
        return new GameDetail(gameId, title, "Short.", "https://placehold.co/400x225",
                List.of("Action"), 1, false, "Long.", "Publisher", "Developer", LocalDate.of(2026, 2, 1),
                List.of("EU", "UK", "US"), null, null);
    }
}
