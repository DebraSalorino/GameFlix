package com.gameflix.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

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
        // Only form submissions count; showing the forms (GET) is never limited.
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        String address = request.getRemoteAddr();

        if ("/login".equals(request.getRequestURI())) {
            // Per account: the submitted email, in one letter case, so "Debra@" and "debra@" match.
            String email = request.getParameter("email");
            if (email != null && !email.isBlank()) {
                String accountKey = "login-account:" + email.trim().toLowerCase(Locale.ROOT);
                if (!rateLimiter.tryAcquire(accountKey, loginPerAccount, LOGIN_WINDOW)) {
                    throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(accountKey, LOGIN_WINDOW));
                }
            }
            // Per address: one browser trying many accounts.
            String addressKey = "login-ip:" + address;
            if (!rateLimiter.tryAcquire(addressKey, loginPerIp, LOGIN_WINDOW)) {
                throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(addressKey, LOGIN_WINDOW));
            }
        }

        if ("/register".equals(request.getRequestURI())) {
            String registerKey = "register-ip:" + address;
            if (!rateLimiter.tryAcquire(registerKey, registerPerIp, REGISTER_WINDOW)) {
                throw new TooManyAttemptsException(rateLimiter.minutesUntilAllowed(registerKey, REGISTER_WINDOW));
            }
        }
        return true;
    }
}
