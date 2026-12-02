package com.gameflix.subscription;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * The starting point of the Subscription Service: running this class starts the whole service
 * on port 8083.
 *
 * <p>Where it sits: before any request arrives. Spring finds every {@code @RestController},
 * {@code @Service}, {@code @Configuration} and {@code @Component} in this package, creates one of
 * each, connects them through their constructors and starts the web server.
 *
 * <p>Satisfies docs/SPEC.md section 3 (component subscription-service, port 8083, package
 * {@code com.gameflix.subscription}) and section 7 (a fixed {@code Clock} in the tests).
 */
// @SpringBootApplication: turns on Spring Boot's automatic setup and scans this package for beans.
@SpringBootApplication
public class SubscriptionServiceApplication {

    /**
     * Java calls this method first when the program starts.
     *
     * @param args command-line arguments, passed on to Spring (none are needed)
     */
    public static void main(String[] args) {
        SpringApplication.run(SubscriptionServiceApplication.class, args);
    }

    /**
     * The clock every rule about "now" reads (period end, active sessions, license window).
     *
     * @return the real clock, in UTC. Tests build the services with a fixed clock instead.
     */
    // @Bean: the returned object is created once and injected wherever a Clock is needed.
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
