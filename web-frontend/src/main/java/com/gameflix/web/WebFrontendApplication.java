package com.gameflix.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * The starting point of the Web Frontend: running this class starts the web pages on port 8081.
 *
 * <p>Where it sits: before any request arrives. Spring finds the page controllers, the three
 * service clients, {@link TokenCookie} and {@link ServiceErrorHandler}, connects them, and starts
 * the web server. The pages are Thymeleaf templates in {@code src/main/resources/templates}.
 *
 * <p>Satisfies docs/SPEC.md section 3 (component web-frontend, port 8081, package
 * {@code com.gameflix.web}) and section 8.
 */
// @SpringBootApplication: turns on Spring Boot's automatic setup and scans this package for beans.
@SpringBootApplication
public class WebFrontendApplication {

    /**
     * Java calls this method first when the program starts.
     *
     * @param args command-line arguments, passed on to Spring (none are needed)
     */
    public static void main(String[] args) {
        SpringApplication.run(WebFrontendApplication.class, args);
    }

    /**
     * The clock the frontend's time rules read (first: the rate limiter's windows,
     * docs/SPEC-R2.md section 5).
     *
     * @return the real clock, in UTC; tests use a fixed one
     */
    // @Bean: the returned object is created once and injected wherever a Clock is needed.
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
