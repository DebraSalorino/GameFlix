package com.gameflix.web;

import com.gameflix.web.dto.TokenResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sign-in and sign-out pages with the two cookies (run 06 review finding 2; docs/SPEC-R2.md
 * section 8.1). Mocked clients, a real TokenCookie, no server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AccountPageControllerTest {

    @Mock
    private AuthClient authClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    /**
     * Rule: a successful sign-in stores both tokens.
     * Sends: POST /login where Auth returns access "a.b.c" and refresh "R".
     * Expects: redirect home; Set-Cookie gf_token=a.b.c and gf_refresh=R.
     */
    @Test
    void login_setsBothCookies() {
        AccountPageController controller = new AccountPageController(authClient, subscriptionClient, new TokenCookie());
        when(authClient.login("debra@example.test", "correct-horse-battery"))
                .thenReturn(new TokenResult("a.b.c", "Bearer", 900, "R", Instant.parse("2026-12-14T12:00:00Z")));
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.login("debra@example.test", "correct-horse-battery", response, new ExtendedModelMap());

        assertEquals("redirect:/", view);
        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(cookies.get(0).startsWith("gf_token=a.b.c;"));
        assertTrue(cookies.get(1).startsWith("gf_refresh=R;"));
    }

    /**
     * Rule (assumption 4): sign-out revokes the refresh token on Auth and clears both cookies,
     * even when Auth cannot be reached.
     * Sends: POST /logout with cookie gf_refresh=R while authClient.logout throws
     * ResourceAccessException.
     * Expects: authClient.logout("R") was called; both cookies deleted (Max-Age=0); redirect home.
     */
    @Test
    void logout_callsAuth_andClearsBothCookies_evenWhenAuthIsDown() {
        AccountPageController controller = new AccountPageController(authClient, subscriptionClient, new TokenCookie());
        doThrow(new ResourceAccessException("down")).when(authClient).logout("R");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_refresh", "R"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.logout(request, response);

        assertEquals("redirect:/", view);
        verify(authClient).logout("R");
        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(cookies.get(0).startsWith("gf_token=;") && cookies.get(0).contains("Max-Age=0"));
        assertTrue(cookies.get(1).startsWith("gf_refresh=;") && cookies.get(1).contains("Max-Age=0"));
    }
}
