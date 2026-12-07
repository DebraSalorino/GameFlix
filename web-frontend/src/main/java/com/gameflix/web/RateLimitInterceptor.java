package com.gameflix.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

import java.time.Duration;
import java.util.Locale;

/**
 * Applies the sign-in and registration limits before those forms reach their controller.
 *
 * <p>Where it sits: registered by {@link WebConfig} for {@code /login} and {@code /register};
 * Spring MVC calls {@link #preHandle} before {@code AccountPageController}. Over a limit it throws
 * {@link TooManyAttemptsException}, so neither the controller nor the Auth Service is called.
 *
 * <p>Satisfies docs/SPEC-R2.md section 5 (login: 15 per email and 30 per address in 15 minutes;
 * registration: 3 per address per hour; REQ-SEC-007 to 009; D-72).
 */
// @Component: Spring creates one shared instance; WebConfig adds it for the two paths.
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    // Window lengths (docs/SPEC-R2.md section 5).
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    private static final Duration REGISTER_WINDOW = Duration.ofHours(1);

    // Works out the request path the same way Spring MVC's routing does.
    private static final UrlPathHelper URL_PATH_HELPER = UrlPathHelper.defaultInstance;

    private final RateLimiter rateLimiter;
    private final int loginPerAccount;
    private final int loginPerIp;
    private final int registerPerIp;

    /**
     * @param rateLimiter     counts attempts
     * @param loginPerAccount sign-ins allowed per email per 15 minutes (RATE_LIMIT_LOGIN_PER_ACCOUNT)
     * @param loginPerIp      sign-ins allowed per address per 15 minutes (RATE_LIMIT_LOGIN_PER_IP)
     * @param registerPerIp   registrations allowed per address per hour (RATE_LIMIT_REGISTER_PER_IP)
     */
    // @Value: copies a property from application.properties into the parameter.
    public RateLimitInterceptor(RateLimiter rateLimiter,
                                @Value("${gameflix.rate-limit.login-per-account}") int loginPerAccount,
                                @Value("${gameflix.rate-limit.login-per-ip}") int loginPerIp,
                                @Value("${gameflix.rate-limit.register-per-ip}") int registerPerIp) {
        this.rateLimiter = rateLimiter;
        this.loginPerAccount = loginPerAccount;
        this.loginPerIp = loginPerIp;
        this.registerPerIp = registerPerIp;
    }

    /**
     * Counts a form submission and refuses it when over a limit.
     *
     * @param request  the browser's request
     * @param response the response (unused here; the 429 page comes from ServiceErrorHandler)
     * @param handler  the controller method about to run
     * @return true when the request may continue
     * @throws TooManyAttemptsException when a limit is reached
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // SECURITY: only form submissions count; showing the forms (GET) is never limited.
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        // SECURITY: the path as Spring routes it (decoded, without ";..." parameters), so
        // "/login;x=1" or "/%6Cogin" cannot slip past the check (run 08 review).
        String path = URL_PATH_HELPER.getLookupPathForRequest(request);
        String address = request.getRemoteAddr();

        if ("/login".equals(path)) {
            String addressKey = "login-ip:" + address;
            String accountKey = accountKey(request.getParameter("email"));

            // SECURITY: check every limit first and count only when all pass, so a refused attempt
            // is counted nowhere (D-88).
            if (!rateLimiter.wouldAllow(addressKey, loginPerIp, LOGIN_WINDOW)) {
                throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(addressKey, LOGIN_WINDOW));
            }
            if (accountKey != null && !rateLimiter.wouldAllow(accountKey, loginPerAccount, LOGIN_WINDOW)) {
                throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(accountKey, LOGIN_WINDOW));
            }
            // Count the attempt against the address and, when an email was sent, the account.
            rateLimiter.tryAcquire(addressKey, loginPerIp, LOGIN_WINDOW);
            if (accountKey != null) {
                rateLimiter.tryAcquire(accountKey, loginPerAccount, LOGIN_WINDOW);
            }
        }

        if ("/register".equals(path)) {
            String registerKey = "register-ip:" + address;
            if (!rateLimiter.tryAcquire(registerKey, registerPerIp, REGISTER_WINDOW)) {
                throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(registerKey, REGISTER_WINDOW));
            }
        }
        // SECURITY: when over a limit the exception above stops the request here, so the sign-in
        // or registration call to the Auth Service is never made.
        return true;
    }

    /**
     * The per-account key for a submitted email: trimmed, lower-cased (SECURITY: letter case cannot
     * dodge the limit) and cut to 254 characters (the longest valid email), so made-up long emails
     * cannot make huge keys.
     *
     * @param email the submitted email, possibly missing
     * @return the key, or null when no email was sent (then only the address limit applies)
     */
    private static String accountKey(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254) {
            normalized = normalized.substring(0, 254);
        }
        return "login-account:" + normalized;
    }
}
