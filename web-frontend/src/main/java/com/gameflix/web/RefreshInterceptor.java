package com.gameflix.web;

import com.gameflix.web.dto.TokenResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Keeps a user signed in: before each page, if the access cookie has expired but the refresh
 * cookie is still there, it gets new tokens from the Auth Service.
 *
 * <p>Where it sits: Spring MVC calls {@link #preHandle} before every page controller (registered by
 * {@link WebConfig}). It uses {@link TokenCookie}, the only other class that touches the cookies
 * (rule E-8), and {@link AuthClient#refresh}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.1 ("when gf_token is missing and gf_refresh is present, it
 * calls POST /api/v1/auth/refresh, sets both cookies and continues the request with the new token.
 * If the refresh fails, both cookies are cleared").
 */
// @Component: Spring creates one shared instance; WebConfig adds it to every page request.
@Component
public class RefreshInterceptor implements HandlerInterceptor {

    private final TokenCookie tokenCookie;
    private final AuthClient authClient;

    /**
     * @param tokenCookie reads and writes the sign-in cookies
     * @param authClient  calls the Auth Service's refresh endpoint
     */
    public RefreshInterceptor(TokenCookie tokenCookie, AuthClient authClient) {
        this.tokenCookie = tokenCookie;
        this.authClient = authClient;
    }

    /**
     * Refreshes the tokens if needed, then always lets the page run.
     *
     * @param request  the browser's request
     * @param response the response (gains the new or deleting Set-Cookie headers)
     * @param handler  the page controller method about to run
     * @return always true: the page runs, signed in or not
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Nothing to do while the access cookie is still there, or when there is no refresh cookie.
        if (tokenCookie.read(request) != null) {
            return true;
        }
        String refreshToken = tokenCookie.readRefresh(request);
        if (refreshToken == null) {
            return true;
        }

        try {
            // Exchange the refresh token; store both new tokens in the browser, and let this
            // request already use the new access token.
            TokenResult tokens = authClient.refresh(refreshToken);
            tokenCookie.write(response, tokens.accessToken(), tokens.refreshToken());
            tokenCookie.useForThisRequest(request, tokens.accessToken());
            tokenCookie.useRefreshForThisRequest(request, tokens.refreshToken());
        } catch (RestClientException refreshFailed) {
            // SECURITY: a refused (or unreachable) refresh signs the browser out completely.
            tokenCookie.clear(response);
        }
        return true;
    }
}
