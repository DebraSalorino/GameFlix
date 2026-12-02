package com.gameflix.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Everything about the sign-in cookie: writing the token into it, reading it back, clearing it.
 *
 * <p>Where it sits: the login page controller calls {@link #write} after a successful login;
 * every page controller calls {@link #read} to get the token it forwards to the services as
 * {@code Authorization: Bearer <token>}; logout and the 401 handler call {@link #clear}.
 *
 * <p>Satisfies docs/SPEC.md section 8, "Sign-in state" (cookie {@code gf_token}: HttpOnly,
 * SameSite=Strict, Path=/, Max-Age 900) and section 11, rule E-8 (all cookie and token handling in
 * one class, so refresh tokens later change only this class and the 401 handler).
 */
// @Component: Spring creates one shared instance and injects it into the controllers.
@Component
public class TokenCookie {

    // The cookie's name (docs/SPEC.md section 8).
    static final String COOKIE_NAME = "gf_token";

    // 900 seconds = 15 minutes, the token's own lifetime, so the cookie and the token end together.
    private static final long MAX_AGE_SECONDS = 900;

    /**
     * Reads the token from the request's cookie.
     *
     * @param request the browser's request
     * @return the token, or null when the user is not signed in
     */
    public String read(HttpServletRequest request) {
        // getCookies() returns null (not an empty array) when the browser sent no cookies at all.
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Stores the token in the browser after a successful login.
     *
     * @param response the response that will carry the Set-Cookie header
     * @param token    the access token from the Auth Service
     */
    public void write(HttpServletResponse response, String token) {
        addCookie(response, token, MAX_AGE_SECONDS);
    }

    /**
     * Removes the token from the browser (logout, or any 401 from a service).
     *
     * @param response the response that will carry the Set-Cookie header
     */
    public void clear(HttpServletResponse response) {
        // A cookie with the same name and path, an empty value and Max-Age 0 tells the browser to delete it.
        addCookie(response, "", 0);
    }

    /**
     * Builds the Set-Cookie header with the security attributes the spec requires.
     *
     * @param response      where to add the header
     * @param value         the cookie's value
     * @param maxAgeSeconds how long the browser keeps it (0 = delete now)
     */
    private void addCookie(HttpServletResponse response, String value, long maxAgeSeconds) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, value)
                // SECURITY: HttpOnly — page scripts cannot read the cookie, so an injected script
                // cannot steal the token.
                .httpOnly(true)
                // SECURITY: SameSite=Strict — the browser never sends the cookie with a request
                // started by another website, which blocks cross-site request forgery (CSRF) on
                // our forms. There is no Secure flag because HTTPS is deferred (D-49).
                .sameSite("Strict")
                // Sent with every page of this site.
                .path("/")
                .maxAge(maxAgeSeconds)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
