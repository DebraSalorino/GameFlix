package com.gameflix.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link RefreshInterceptor} before every page, {@link RateLimitInterceptor} before
 * the sign-in and registration forms, and {@link AdminInterceptor} before the administrator pages.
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
    private final AdminInterceptor adminInterceptor;

    /**
     * @param refreshInterceptor   the interceptor that refreshes expired sign-ins
     * @param rateLimitInterceptor the sign-in and registration limits (docs/SPEC-R2.md section 5)
     * @param adminInterceptor     lets only administrators reach /admin (run 20)
     */
    public WebConfig(RefreshInterceptor refreshInterceptor, RateLimitInterceptor rateLimitInterceptor,
                     AdminInterceptor adminInterceptor) {
        this.refreshInterceptor = refreshInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.adminInterceptor = adminInterceptor;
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
        // After the refresh, so a just-refreshed token counts: only administrators reach /admin.
        registry.addInterceptor(adminInterceptor).addPathPatterns("/admin", "/admin/**");
    }
}
