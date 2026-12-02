package com.gameflix.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * The starting point of the Catalog Service: running this class starts the whole service on
 * port 8082.
 *
 * <p>Where it sits: before any request arrives. Spring finds every {@code @RestController},
 * {@code @Service}, {@code @Configuration} and {@code @Component} in this package, creates one
 * object of each, connects them through their constructors and starts the web server.
 *
 * <p>Satisfies docs/SPEC.md section 3 (component catalog-service, port 8082, package
 * {@code com.gameflix.catalog}) and section 6 ("Inject a java.time.Clock bean so tests can fix
 * now").
 */
// @SpringBootApplication: turns on Spring Boot's automatic setup and scans this package for beans.
@SpringBootApplication
public class CatalogServiceApplication {

    /**
     * Java calls this method first when the program starts.
     *
     * @param args command-line arguments, passed on to Spring (none are needed)
     */
    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }

    /**
     * The clock every rule about "now" reads (visible, leaving soon, seed dates).
     *
     * @return the real clock, in UTC. Tests build {@code GameService} with a fixed clock instead.
     */
    // @Bean: the object this method returns is created once and injected wherever a Clock is needed.
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
