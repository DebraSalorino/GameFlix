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
 * one class). Release 2 adds the refresh cookie {@code gf_refresh} and shortens {@code gf_token}
 * to 840 seconds (docs/SPEC-R2.md section 8.1); {@link RefreshInterceptor} is the one other
 * place that handles tokens.
 */
// @Component: Spring creates one shared instance and injects it into the controllers.
@Component
public class TokenCookie {

    /** The access token's cookie (docs/SPEC.md section 8; SPEC-R2 section 8.1). */
    public static final String ACCESS_COOKIE = "gf_token";

    /** The refresh token's cookie (docs/SPEC-R2.md section 8.1). */
    public static final String REFRESH_COOKIE = "gf_refresh";

    // The release 1 name of the access cookie, kept for existing callers.
    static final String COOKIE_NAME = ACCESS_COOKIE;

    // Request attribute holding an access token that RefreshInterceptor obtained during this
    // request; the browser only sends the new cookie with its next request.
    static final String REFRESHED_ACCESS_ATTRIBUTE = "gameflix.web.refreshedAccessToken";

    // The same for the new refresh token: the old cookie value is already used up (run 10 review).
    static final String REFRESHED_REFRESH_ATTRIBUTE = "gameflix.web.refreshedRefreshToken";

    // 840 seconds: one minute less than the access token's 15 minutes, so the cookie disappears
    // before the token expires and the refresh happens in time (docs/SPEC-R2.md section 8.1).
    private static final long ACCESS_MAX_AGE_SECONDS = 840;

    // 7 days, the refresh token's own lifetime.
    private static final long REFRESH_MAX_AGE_SECONDS = 604800;

    /**
     * Reads the access token: one refreshed during this request first, otherwise the cookie.
     *
     * @param request the browser's request
     * @return the access token, or null when the user is not signed in
     */
    public String read(HttpServletRequest request) {
        // A token RefreshInterceptor just obtained counts for the rest of this request.
        Object refreshed = request.getAttribute(REFRESHED_ACCESS_ATTRIBUTE);
        if (refreshed instanceof String refreshedToken) {
            return refreshedToken;
        }
        return readCookie(request, ACCESS_COOKIE);
    }

    /**
     * Reads the refresh token from its cookie.
     *
     * @param request the browser's request
     * @return the refresh token, or null when there is none
     */
    public String readRefresh(HttpServletRequest request) {
        // A refresh token RefreshInterceptor just obtained replaces the (now used) cookie value.
        Object refreshed = request.getAttribute(REFRESHED_REFRESH_ATTRIBUTE);
        if (refreshed instanceof String refreshedToken) {
            return refreshedToken;
        }
        return readCookie(request, REFRESH_COOKIE);
    }

    /**
     * Stores both tokens in the browser after a login or a refresh.
     *
     * @param response     the response that will carry the two Set-Cookie headers
     * @param accessToken  the access token from the Auth Service
     * @param refreshToken the refresh token from the Auth Service
     */
    public void write(HttpServletResponse response, String accessToken, String refreshToken) {
        addCookie(response, ACCESS_COOKIE, accessToken, ACCESS_MAX_AGE_SECONDS);
        addCookie(response, REFRESH_COOKIE, refreshToken, REFRESH_MAX_AGE_SECONDS);
    }

    /**
     * Replaces only the access token, after a profile was selected (docs/SPEC-R2.md section 4.4);
     * the refresh token stays the same.
     *
     * @param response    the response that will carry the Set-Cookie header
     * @param accessToken the new access token
     */
    public void writeAccess(HttpServletResponse response, String accessToken) {
        addCookie(response, ACCESS_COOKIE, accessToken, ACCESS_MAX_AGE_SECONDS);
    }

    /**
     * Makes a token refreshed during this request visible to {@link #read} until the request ends.
     *
     * @param request     the browser's request
     * @param accessToken the new access token
     */
    public void useForThisRequest(HttpServletRequest request, String accessToken) {
        request.setAttribute(REFRESHED_ACCESS_ATTRIBUTE, accessToken);
    }

    /**
     * Makes a refresh token obtained during this request visible to {@link #readRefresh}, so a
     * page that sends the refresh token to Auth (selecting a profile) uses the new one, not the
     * cookie's value that was just used up (run 10 review).
     *
     * @param request      the browser's request
     * @param refreshToken the new refresh token
     */
    public void useRefreshForThisRequest(HttpServletRequest request, String refreshToken) {
        request.setAttribute(REFRESHED_REFRESH_ATTRIBUTE, refreshToken);
    }

    /**
     * Removes both tokens from the browser (logout, a failed refresh, or any 401 from a service).
     *
     * @param response the response that will carry the Set-Cookie headers
     */
    public void clear(HttpServletResponse response) {
        // A cookie with the same name and path, an empty value and Max-Age 0 tells the browser to delete it.
        addCookie(response, ACCESS_COOKIE, "", 0);
        addCookie(response, REFRESH_COOKIE, "", 0);
    }

    /**
     * Finds one cookie's value.
     *
     * @param request the browser's request
     * @param name    the cookie's name
     * @return its value, or null when absent or blank
     */
    private String readCookie(HttpServletRequest request, String name) {
        // getCookies() returns null (not an empty array) when the browser sent no cookies at all.
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Builds the Set-Cookie header with the security attributes the spec requires.
     *
     * @param response      where to add the header
     * @param name          the cookie's name
     * @param value         the cookie's value
     * @param maxAgeSeconds how long the browser keeps it (0 = delete now)
     */
    private void addCookie(HttpServletResponse response, String name, String value, long maxAgeSeconds) {
        ResponseCookie cookie = ResponseCookie.from(name, value)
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
