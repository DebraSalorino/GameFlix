package com.gameflix.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link RefreshInterceptor} so it runs before every page.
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

    /** @param refreshInterceptor the interceptor that refreshes expired sign-ins */
    public WebConfig(RefreshInterceptor refreshInterceptor) {
        this.refreshInterceptor = refreshInterceptor;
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
        registry.addInterceptor(refreshInterceptor).excludePathPatterns("/error");
    }
}
