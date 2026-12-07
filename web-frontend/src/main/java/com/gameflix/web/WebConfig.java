package com.gameflix.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link RefreshInterceptor} before every page and {@link RateLimitInterceptor} before
 * the sign-in and registration forms.
 *
 * <p>Where it sits: read by Spring MVC at startup; afterwards every request goes interceptor →
 * page controller.
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.1 ("One interceptor runs before every page").
 */
// @Configuration: a class Spring reads for settings at startup. WebMvcConfigurer: lets it add
// interceptors to Spring MVC.
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RefreshInterceptor refreshInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;

    /**
     * @param refreshInterceptor   the interceptor that refreshes expired sign-ins
     * @param rateLimitInterceptor the sign-in and registration limits (docs/SPEC-R2.md section 5)
     */
    public WebConfig(RefreshInterceptor refreshInterceptor, RateLimitInterceptor rateLimitInterceptor) {
        this.refreshInterceptor = refreshInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    /**
     * Adds the refresh interceptor for every path.
     *
     * @param registry Spring MVC's list of interceptors
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Not on /error: a refresh that already failed for this request must not be tried again
        // when Spring forwards to the error page (run 06 review).
        // Rate limits first (only the two form submissions they protect), so a refused attempt
        // does not even refresh tokens; then the refresh check for every page except /error.
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/login", "/register");
        registry.addInterceptor(refreshInterceptor).excludePathPatterns("/error");
    }
}
