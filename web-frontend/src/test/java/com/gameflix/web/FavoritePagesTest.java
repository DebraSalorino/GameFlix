package com.gameflix.web;

import com.gameflix.web.dto.FavoriteGame;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The favorites page and the add/remove form posts (run 13-favorites, spec.md AC-3 and AC-4;
 * idea.md "Done when" 4; docs/SPEC-R2.md sections 6.2 and 8.4).
 *
 * <p>Where it sits: the browser asks {@link FavoritePageController}, which checks the selected
 * profile with {@link ProfileCheck} and calls the Catalog Service through {@link CatalogClient}.
 * Here the controller methods are called directly with mocked clients and a real
 * {@link TokenCookie}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class FavoritePagesTest {

    // One available favorite, as listFavorites would return it.
    private static final FavoriteGame EMBER = new FavoriteGame(5L, "Ember Wastes Run", "Short.",
            "https://placehold.co/400x225", List.of("Action"), 1, false, true);

    // @Mock: a stand-in that does only what a test tells it to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private ProfileCheck profileCheck;

    // ------------------------------------------------------------------ GET /favorites

    /**
     * Rule AC-3: the favorites page needs a sign-in.
     * Sends: GET /favorites with no cookies.
     * Expects: "redirect:/login"; Catalog never called.
     */
    @Test
    void favorites_withoutToken_redirectsToLogin() {
        String view = controller().favorites(new MockHttpServletRequest(), new ExtendedModelMap());

        assertEquals("redirect:/login", view);
        verifyNoInteractions(catalogClient);
    }

    /**
     * Rule AC-3 (idea.md "Done when" 4; SPEC-R2 8.4): without a selected profile the page sends
     * the user to the picker.
     * Sends: GET /favorites with gf_token=T; hasSelectedProfile("T") is false.
     * Expects: "redirect:/profiles"; listFavorites never called.
     */
    @Test
    void favorites_withoutProfile_redirectsToPicker() {
        when(profileCheck.hasSelectedProfile("T")).thenReturn(false);

        String view = controller().favorites(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/profiles", view);
        verify(catalogClient, never()).listFavorites(anyString());
    }

    /**
     * Rule AC-3: with a profile, the page lists the profile's favorites.
     * Sends: GET /favorites with gf_token=T; a profile is selected; listFavorites("T") returns Ember.
     * Expects: view "favorites"; model "favorites" is that list.
     */
    @Test
    void favorites_withProfile_listsFavorites() {
        when(profileCheck.hasSelectedProfile("T")).thenReturn(true);
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().favorites(signedInRequest(), model);

        assertEquals("favorites", view);
        assertEquals(List.of(EMBER), model.get("favorites"));
    }

    // ------------------------------------------------------------------ POST add / remove

    /**
     * Rule AC-4: the add form returns the user to the page it was posted from.
     * Sends: POST /favorites/5 with returnTo "/games/5" and gf_token=T.
     * Expects: addFavorite("T", 5); "redirect:/games/5".
     */
    @Test
    void add_redirectsBackToReturnTo() {
        allowProfile();

        String view = controller().addFavorite(5L, "/games/5", signedInRequest());

        assertEquals("redirect:/games/5", view);
        verify(catalogClient).addFavorite("T", 5L);
    }

    /**
     * Run 13 review (SECURITY: no open redirect). Rule: a backslash, a control character or a
     * "{" placeholder in returnTo is refused.
     * Sends: POST /favorites/5 with returnTo "/\\evil.example", "/\t/evil.example", "/{gameId}x".
     * Expects: "redirect:/favorites" each time.
     */
    @Test
    void addFavorite_trickyReturnTo_goesToFavorites() {
        assertEquals("redirect:/favorites", controller().addFavorite(5L, "/\\evil.example", signedInRequest()));
        assertEquals("redirect:/favorites", controller().addFavorite(5L, "/\t/evil.example", signedInRequest()));
        assertEquals("redirect:/favorites", controller().addFavorite(5L, "/{gameId}x", signedInRequest()));
    }

    /**
     * Rule AC-4 (SECURITY: no open redirect): a returnTo of another site is ignored.
     * Sends: POST /favorites/5 with returnTo "//evil.example" and gf_token=T.
     * Expects: "redirect:/favorites".
     */
    @Test
    void add_withProtocolRelativeReturnTo_redirectsToFavorites() {
        allowProfile();

        String view = controller().addFavorite(5L, "//evil.example", signedInRequest());

        assertEquals("redirect:/favorites", view);
    }

    /**
     * Rule AC-4 (SECURITY: no open redirect): an absolute URL is ignored too.
     * Sends: POST /favorites/5 with returnTo "https://evil.example/" and gf_token=T.
     * Expects: "redirect:/favorites".
     */
    @Test
    void add_withAbsoluteReturnTo_redirectsToFavorites() {
        allowProfile();

        String view = controller().addFavorite(5L, "https://evil.example/", signedInRequest());

        assertEquals("redirect:/favorites", view);
    }

    /**
     * Rule AC-4: without returnTo the user lands on the favorites page.
     * Sends: POST /favorites/5 with no returnTo and gf_token=T.
     * Expects: addFavorite("T", 5); "redirect:/favorites".
     */
    @Test
    void add_withoutReturnTo_redirectsToFavorites() {
        allowProfile();

        String view = controller().addFavorite(5L, null, signedInRequest());

        assertEquals("redirect:/favorites", view);
        verify(catalogClient).addFavorite("T", 5L);
    }

    /**
     * Rule AC-4 (SPEC-R2 8.4): when Catalog says no profile is selected (409), the user is sent
     * to the picker.
     * Sends: POST /favorites/5 with returnTo "/" and gf_token=T; addFavorite throws 409
     * "Choose a profile first".
     * Expects: "redirect:/profiles".
     */
    @Test
    void add_whenCatalogAnswers409_redirectsToPicker() {
        allowProfile();
        doThrow(ProfilePagesTest.conflict("Choose a profile first")).when(catalogClient).addFavorite("T", 5L);

        String view = controller().addFavorite(5L, "/", signedInRequest());

        assertEquals("redirect:/profiles", view);
    }

    /**
     * Rule AC-4: the add form needs a sign-in.
     * Sends: POST /favorites/5 with no cookies.
     * Expects: "redirect:/login"; Catalog never called.
     */
    @Test
    void add_withoutToken_redirectsToLogin() {
        String view = controller().addFavorite(5L, "/games/5", new MockHttpServletRequest());

        assertEquals("redirect:/login", view);
        verify(catalogClient, never()).addFavorite(anyString(), anyLong());
    }

    /**
     * Rule AC-3 and AC-4: the remove form deletes the favorite and goes back.
     * Sends: POST /favorites/5/remove with returnTo "/favorites" and gf_token=T.
     * Expects: removeFavorite("T", 5); "redirect:/favorites".
     */
    @Test
    void remove_callsCatalogAndRedirectsBack() {
        allowProfile();

        String view = controller().removeFavorite(5L, "/favorites", signedInRequest());

        assertEquals("redirect:/favorites", view);
        verify(catalogClient).removeFavorite("T", 5L);
    }

    /**
     * Rule AC-4: the remove form also returns to the game page it came from.
     * Sends: POST /favorites/5/remove with returnTo "/games/5" and gf_token=T.
     * Expects: removeFavorite("T", 5); "redirect:/games/5".
     */
    @Test
    void remove_redirectsBackToReturnTo() {
        allowProfile();

        String view = controller().removeFavorite(5L, "/games/5", signedInRequest());

        assertEquals("redirect:/games/5", view);
        verify(catalogClient).removeFavorite("T", 5L);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with the mocks and a real TokenCookie */
    private FavoritePageController controller() {
        return new FavoritePageController(catalogClient, new TokenCookie(), profileCheck);
    }

    /**
     * The form posts do not have to ask for the profile (Catalog's 409 covers that), but they may;
     * lenient so the test passes either way.
     */
    private void allowProfile() {
        lenient().when(profileCheck.hasSelectedProfile("T")).thenReturn(true);
    }

    /** @return a request carrying gf_token=T, as a signed-in browser sends it */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"));
        return request;
    }
}
