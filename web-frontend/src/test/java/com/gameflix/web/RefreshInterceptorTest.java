package com.gameflix.web;

import com.gameflix.web.dto.TokenResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RefreshInterceptor} (run 06-refresh-tokens, spec.md AC-7 and AC-8;
 * docs/SPEC-R2.md section 8.1; rule E-8).
 *
 * <p>Where it sits: the interceptor runs before every page controller. When the short-lived
 * {@code gf_token} cookie is gone but {@code gf_refresh} is still there, it asks Auth for a new
 * pair, sets both cookies and lets the page see the new access token through
 * {@link TokenCookie#read}. Here it is called directly with Spring's test request and response; the
 * real {@link TokenCookie} is used and {@link AuthClient} is a Mockito stand-in.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class RefreshInterceptorTest {

    // @Mock: a stand-in for the Auth Service client; each test says what refresh() does.
    @Mock
    private AuthClient authClient;

    private final TokenCookie tokenCookie = new TokenCookie();

    private RefreshInterceptor interceptor;

    /** Builds the real interceptor with the real cookie helper and the mock client. */
    @BeforeEach
    void setUp() {
        interceptor = new RefreshInterceptor(tokenCookie, authClient);
    }

    /**
     * Rule AC-7: a request with only gf_refresh is refreshed: both cookies are set and the new
     * access token counts for the rest of this request.
     * Sends: preHandle for a request whose only cookie is gf_refresh=R; Auth answers with access
     * token "new.access" and refresh token "R2".
     * Expects: true; two Set-Cookie headers, one starting "gf_token=new.access;" and one starting
     * "gf_refresh=R2;"; tokenCookie.read(request) returns "new.access".
     */
    @Test
    void onlyRefreshCookie_refreshes_setsBothCookies_andTokenIsVisible() throws Exception {
        when(authClient.refresh("R")).thenReturn(refreshed());
        MockHttpServletRequest request = requestWithCookies(new Cookie("gf_refresh", "R"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean carryOn = interceptor.preHandle(request, response, new Object());

        assertTrue(carryOn);
        List<String> setCookies = response.getHeaders("Set-Cookie");
        assertEquals(2, setCookies.size());
        assertTrue(anyStartsWith(setCookies, "gf_token=new.access;"), "gf_token cookie missing: " + setCookies);
        assertTrue(anyStartsWith(setCookies, "gf_refresh=R2;"), "gf_refresh cookie missing: " + setCookies);
        assertEquals("new.access", tokenCookie.read(request));
    }

    /**
     * Rule AC-7 (failure path): if the refresh is refused, both cookies are cleared and the request
     * continues signed out.
     * Sends: preHandle for a request with only gf_refresh=R; Auth answers 401.
     * Expects: true; Set-Cookie headers deleting gf_token and gf_refresh (empty value, Max-Age=0);
     * tokenCookie.read(request) returns null.
     */
    @Test
    void refreshRefused_clearsBothCookies_andContinuesSignedOut() throws Exception {
        when(authClient.refresh("R")).thenThrow(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));
        MockHttpServletRequest request = requestWithCookies(new Cookie("gf_refresh", "R"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean carryOn = interceptor.preHandle(request, response, new Object());

        assertTrue(carryOn);
        List<String> setCookies = response.getHeaders("Set-Cookie");
        assertTrue(anyStartsWithAndContains(setCookies, "gf_token=;", "Max-Age=0"), "gf_token not cleared: " + setCookies);
        assertTrue(anyStartsWithAndContains(setCookies, "gf_refresh=;", "Max-Age=0"), "gf_refresh not cleared: " + setCookies);
        assertNull(tokenCookie.read(request));
    }

    /**
     * Rule AC-7: a request that still has its access token is left alone.
     * Sends: preHandle for a request with gf_token=T and gf_refresh=R.
     * Expects: true; Auth is never called; no Set-Cookie header; read(request) returns "T".
     */
    @Test
    void accessCookiePresent_doesNotRefresh() throws Exception {
        MockHttpServletRequest request = requestWithCookies(new Cookie("gf_token", "T"), new Cookie("gf_refresh", "R"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean carryOn = interceptor.preHandle(request, response, new Object());

        assertTrue(carryOn);
        verifyNoInteractions(authClient);
        assertTrue(response.getHeaders("Set-Cookie").isEmpty());
        assertEquals("T", tokenCookie.read(request));
    }

    /**
     * Rule AC-7: a visitor with no cookies is left alone (nothing to refresh).
     * Sends: preHandle for a request with no cookies.
     * Expects: true; Auth is never called; no Set-Cookie header.
     */
    @Test
    void noCookies_doesNothing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean carryOn = interceptor.preHandle(request, response, new Object());

        assertTrue(carryOn);
        verifyNoInteractions(authClient);
        assertTrue(response.getHeaders("Set-Cookie").isEmpty());
    }

    // ------------------------------------------------------------------ helpers

    /** @return what Auth answers to a successful refresh: access "new.access", refresh "R2" */
    static TokenResult refreshed() {
        return new TokenResult("new.access", "Bearer", 900, "R2", Instant.parse("2026-12-14T12:00:00Z"));
    }

    /** @return a GET request carrying the given cookies */
    private static MockHttpServletRequest requestWithCookies(Cookie... cookies) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        request.setCookies(cookies);
        return request;
    }

    /** @return true when one of the headers starts with the prefix */
    private static boolean anyStartsWith(List<String> headers, String prefix) {
        for (String header : headers) {
            if (header.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** @return true when one of the headers starts with the prefix and contains the text */
    private static boolean anyStartsWithAndContains(List<String> headers, String prefix, String text) {
        for (String header : headers) {
            if (header.startsWith(prefix) && header.contains(text)) {
                return true;
            }
        }
        return false;
    }
}
