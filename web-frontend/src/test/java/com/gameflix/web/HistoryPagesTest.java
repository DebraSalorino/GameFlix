package com.gameflix.web;

import com.gameflix.web.dto.PlayedGame;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The play history page (run 14-play-history, spec.md AC-5; idea.md "Behavior" 6;
 * docs/SPEC-R2.md sections 6.3 and 8.4).
 *
 * <p>Where it sits: the browser asks {@link HistoryPageController}, which checks the selected
 * profile with {@link ProfileCheck} and calls the Catalog Service through {@link CatalogClient}.
 * Here the controller method is called directly with mocked clients and a real
 * {@link TokenCookie}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class HistoryPagesTest {

    // One game played twice, as listHistory would return it.
    private static final PlayedGame EMBER = new PlayedGame(5L, "Ember Wastes Run", "https://placehold.co/400x225",
            Instant.parse("2026-12-08T12:00:00Z"), 2, true);

    // @Mock: a stand-in that does only what a test tells it to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private ProfileCheck profileCheck;

    /**
     * Rule AC-5: the history page needs a sign-in.
     * Sends: GET /history with no cookies.
     * Expects: "redirect:/login"; Catalog never called.
     */
    @Test
    void history_withoutToken_redirectsToLogin() {
        String view = controller().history(new MockHttpServletRequest(), new ExtendedModelMap());

        assertEquals("redirect:/login", view);
        verifyNoInteractions(catalogClient);
    }

    /**
     * Rule AC-5 (SPEC-R2 8.4): without a selected profile the page sends the user to the picker.
     * Sends: GET /history with gf_token=T; hasSelectedProfile("T") is false.
     * Expects: "redirect:/profiles"; listHistory never called.
     */
    @Test
    void history_withoutProfile_redirectsToPicker() {
        when(profileCheck.hasSelectedProfile("T")).thenReturn(false);

        String view = controller().history(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/profiles", view);
        verify(catalogClient, never()).listHistory(anyString());
    }

    /**
     * Rule AC-5: with a profile, the page lists the profile's history.
     * Sends: GET /history with gf_token=T; a profile is selected; listHistory("T") returns Ember.
     * Expects: view "history"; model "history" is that list.
     */
    @Test
    void history_withProfile_listsHistory() {
        when(profileCheck.hasSelectedProfile("T")).thenReturn(true);
        when(catalogClient.listHistory("T")).thenReturn(List.of(EMBER));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().history(signedInRequest(), model);

        assertEquals("history", view);
        assertEquals(List.of(EMBER), model.get("history"));
    }

    /** @return the controller with the mocks and a real TokenCookie */
    private HistoryPageController controller() {
        return new HistoryPageController(catalogClient, new TokenCookie(), profileCheck);
    }

    /** @return a request carrying gf_token=T, as a signed-in browser sends it */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"));
        return request;
    }
}
