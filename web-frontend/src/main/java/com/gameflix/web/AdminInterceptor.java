package com.gameflix.web;

import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * Lets only an administrator reach the {@code /admin} pages.
 *
 * <p>Where it sits: Spring MVC calls {@link #preHandle} before {@link AdminPageController}
 * (registered by {@link WebConfig} for {@code /admin/**}, after {@link RefreshInterceptor}). It runs
 * before Spring reads the request's parameters, so even a malformed request from someone who is not
 * an administrator gets the 404 page, never a 400 that would reveal the page exists (run 20 review).
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.3 (administrator pages; 404 for anyone else). Catalog
 * checks the role again on every call (rule E-7).
 */
// @Component: Spring creates one shared instance; WebConfig adds it to the /admin paths.
@Component
public class AdminInterceptor implements HandlerInterceptor {

    private final TokenCookie tokenCookie;
    private final AuthClient authClient;

    /**
     * @param tokenCookie reads the sign-in cookie
     * @param authClient  tells who the user is
     */
    public AdminInterceptor(TokenCookie tokenCookie, AuthClient authClient) {
        this.tokenCookie = tokenCookie;
        this.authClient = authClient;
    }

    /**
     * SECURITY: not signed in → the sign-in page; signed in but not ADMIN → the ordinary 404 page.
     *
     * @param request  the browser's request
     * @param response the response (a redirect when not signed in)
     * @param handler  the admin page method about to run
     * @return true when the user is an administrator
     * @throws IOException if the redirect cannot be sent
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String token = tokenCookie.read(request);
        if (token == null) {
            response.sendRedirect("/login");
            return false;
        }
        UserProfile me = authClient.me(token);
        if (me == null || !"ADMIN".equals(me.role())) {
            // ServiceErrorHandler shows "We could not find that page." for this exception.
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", null, null, null);
        }
        return true;
    }
}
