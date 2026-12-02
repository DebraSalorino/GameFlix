package com.gameflix.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ServiceErrorHandler} and {@link TokenCookie}: the 401 redirect, the error
 * page for an unreachable service, and the cookie's security attributes (docs/SPEC.md section 8,
 * assignment requirement A-08, rule E-8).
 *
 * <p>Plain objects and Spring's test request/response; no server or network.
 */
class ServiceErrorHandlerTest {

    private final TokenCookie tokenCookie = new TokenCookie();
    private final ServiceErrorHandler handler = new ServiceErrorHandler(tokenCookie);

    /**
     * Rule: any 401 from a service clears the cookie and redirects to /login?expired.
     * Sends: the 401 handler a fresh response.
     * Expects: "redirect:/login?expired" and a Set-Cookie header that deletes gf_token (Max-Age=0).
     */
    @Test
    void unauthorized_clearsCookie_andRedirectsToLogin() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = handler.handleUnauthorized(response);

        assertEquals("redirect:/login?expired", view);
        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertTrue(setCookie.startsWith("gf_token=;"));
        assertTrue(setCookie.contains("Max-Age=0"));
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
     * Rule: the sign-in cookie is HttpOnly, SameSite=Strict, Path=/, Max-Age 900.
     * Sends: TokenCookie.write with a token.
     * Expects: a Set-Cookie header with exactly those attributes.
     */
    @Test
    void tokenCookie_hasRequiredSecurityAttributes() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        tokenCookie.write(response, "abc.def.ghi");

        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertTrue(setCookie.startsWith("gf_token=abc.def.ghi;"));
        assertTrue(setCookie.contains("Path=/"));
        assertTrue(setCookie.contains("Max-Age=900"));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Strict"));
    }
}
