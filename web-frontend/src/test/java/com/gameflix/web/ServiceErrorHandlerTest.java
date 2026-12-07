package com.gameflix.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Unit tests for {@link ServiceErrorHandler} and {@link TokenCookie}: the 401 redirect, the error
 * page for an unreachable service, and the cookie's security attributes (docs/SPEC.md section 8,
 * assignment requirement A-08, rule E-8).
 *
 * <p>Plain objects and Spring's test request/response; no server or network.
 */
class ServiceErrorHandlerTest {

    private final TokenCookie tokenCookie = new TokenCookie();
    // Run 10-profiles-pages: the handler also needs the profile check (for currentProfile).
    private final ProfileCheck profileCheck = mock(ProfileCheck.class);
    // Run 16-renewal-and-grace: the handler also needs the subscription client (for graceEndsOn).
    private final SubscriptionClient subscriptionClient = mock(SubscriptionClient.class);
    private final ServiceErrorHandler handler = new ServiceErrorHandler(tokenCookie, profileCheck, subscriptionClient);

    /**
     * Rule: any 401 from a service clears the cookies and redirects to /login?expired.
     * Sends: the 401 handler a fresh response.
     * Expects: "redirect:/login?expired", a first Set-Cookie header that deletes gf_token
     * (Max-Age=0) and, since run 06-refresh-tokens (SPEC-R2 8.1, AC-8), a second one that deletes
     * gf_refresh.
     */
    @Test
    void unauthorized_clearsCookie_andRedirectsToLogin() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = handler.handleUnauthorized(response);

        assertEquals("redirect:/login?expired", view);
        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertTrue(setCookie.startsWith("gf_token=;"));
        assertTrue(setCookie.contains("Max-Age=0"));

        // Run 06-refresh-tokens: the refresh cookie is deleted too.
        List<String> setCookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertEquals(2, setCookies.size());
        assertTrue(setCookies.get(1).startsWith("gf_refresh=;"));
        assertTrue(setCookies.get(1).contains("Max-Age=0"));
    }

    /**
     * EDGE CASE. Rule: a service that cannot be reached shows error.html with a plain message.
     * Sends: the handler a ResourceAccessException (what RestClient throws on "connection refused").
     * Expects: template "error", status 503, and a message with no technical details.
     */
    @Test
    void unreachableService_showsErrorPage() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ExtendedModelMap model = new ExtendedModelMap();

        String view = handler.handleServiceDown(new ResourceAccessException("Connection refused"),
                new MockHttpServletRequest(), response, model);

        assertEquals("error", view);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), response.getStatus());
        assertEquals("GameFlix cannot reach one of its services right now. Please try again in a moment.", model.get("message"));
    }

    /**
     * Rule (run 06-refresh-tokens AC-8; SPEC-R2 8.1; REQ-SEC-006 without Secure, D-49): both
     * sign-in cookies are HttpOnly, SameSite=Strict, Path=/, with no Secure flag; gf_token lives
     * 840 seconds and gf_refresh 604800 seconds (7 days).
     * Note: gf_token's Max-Age was 900 until run 06. SPEC-R2 section 8.1 changes it to 840, one
     * minute less than the access token's life, so the browser drops the cookie before the token
     * expires and the refresh interceptor renews it.
     * Sends: TokenCookie.write with an access token and a refresh token.
     * Expects: two Set-Cookie headers with exactly those attributes.
     */
    @Test
    void tokenCookie_hasRequiredSecurityAttributes() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        tokenCookie.write(response, "abc.def.ghi", "refresh-raw");

        List<String> setCookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertEquals(2, setCookies.size());
        String accessCookie = findCookie(setCookies, "gf_token=");
        String refreshCookie = findCookie(setCookies, "gf_refresh=");

        assertTrue(accessCookie.startsWith("gf_token=abc.def.ghi;"));
        assertTrue(accessCookie.contains("Path=/"));
        assertTrue(accessCookie.contains("Max-Age=840"));
        assertTrue(accessCookie.contains("HttpOnly"));
        assertTrue(accessCookie.contains("SameSite=Strict"));
        // SECURITY: no Secure flag while HTTPS is deferred (D-49).
        assertFalse(accessCookie.contains("Secure"));

        assertTrue(refreshCookie.startsWith("gf_refresh=refresh-raw;"));
        assertTrue(refreshCookie.contains("Path=/"));
        assertTrue(refreshCookie.contains("Max-Age=604800"));
        assertTrue(refreshCookie.contains("HttpOnly"));
        assertTrue(refreshCookie.contains("SameSite=Strict"));
        assertFalse(refreshCookie.contains("Secure"));
    }

    /**
     * Finds the Set-Cookie header for one cookie, failing the test if it is missing.
     *
     * @param setCookies all Set-Cookie headers of the response
     * @param prefix     the cookie name followed by "="
     * @return the matching header
     */
    private static String findCookie(List<String> setCookies, String prefix) {
        for (String header : setCookies) {
            if (header.startsWith(prefix)) {
                return header;
            }
        }
        throw new AssertionError("no Set-Cookie header for " + prefix + " in " + setCookies);
    }
}
