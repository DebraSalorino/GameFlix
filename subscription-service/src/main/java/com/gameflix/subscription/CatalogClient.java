package com.gameflix.subscription;

import com.gameflix.subscription.dto.CatalogAccessRules;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Asks the Catalog Service for a game's access rules over HTTP.
 *
 * <p>Where it sits: {@link EntitlementService#startSession} → <b>CatalogClient</b> → Catalog's
 * {@code GET /api/v1/games/{gameId}/access-rules}. It forwards the caller's own
 * {@code Authorization} header, so Catalog checks the same token (decision D-10).
 *
 * <p>Satisfies docs/SPEC.md section 7 ("CatalogClient: a small class using Spring's RestClient,
 * base URL from CATALOG_BASE_URL, forwarding the caller's Authorization header"; "If Catalog
 * returns 404, return 404. If Catalog cannot be reached or returns 5xx, return 503").
 */
// @Component: Spring creates one instance and injects it into EntitlementService.
@Component
public class CatalogClient {

    // The 503 message of docs/SPEC.md section 7.
    static final String CATALOG_UNAVAILABLE_MESSAGE = "GameFlix cannot check access right now. Please try again.";

    private final RestClient restClient;

    /**
     * Builds the HTTP client once, with short timeouts so a hung Catalog cannot hang play requests.
     *
     * @param catalogBaseUrl for example http://localhost:8082 or, in Compose, http://catalog-service:8082
     */
    public CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl) {
        // Give up connecting after 2 seconds and waiting for an answer after 5 seconds; either
        // failure is treated as "Catalog unreachable" (503) below.
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));

        this.restClient = RestClient.builder()
                .baseUrl(catalogBaseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * Fetches the access rules of one game.
     *
     * @param gameId              the game's id
     * @param authorizationHeader the caller's own "Bearer ..." header, forwarded unchanged
     * @return the rules
     * @throws ApiException 404 "Game not found" if Catalog has no such game; 503 if Catalog cannot
     *                      be reached, times out, answers 5xx or anything else unexpected
     */
    public CatalogAccessRules getAccessRules(Long gameId, String authorizationHeader) {
        CatalogAccessRules rules;
        try {
            // GET {base}/api/v1/games/{gameId}/access-rules with the caller's token.
            // retrieve() throws an exception for any 4xx or 5xx answer; body() turns the JSON into
            // the record.
            rules = restClient.get()
                    .uri("/api/v1/games/{gameId}/access-rules", gameId)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader)
                    .retrieve()
                    .body(CatalogAccessRules.class);
        } catch (HttpClientErrorException.NotFound notFound) {
            // Catalog says the game does not exist: pass the 404 on.
            throw new ApiException(HttpStatus.NOT_FOUND, "Game not found");
        } catch (RestClientException failure) {
            // SECURITY: "never grant on missing information". Connection refused, timeout, 5xx,
            // or any other 4xx all mean we cannot know the rules, so the request is refused with
            // 503 and nothing is created.
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, CATALOG_UNAVAILABLE_MESSAGE);
        }

        // An empty answer is missing information too.
        if (rules == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, CATALOG_UNAVAILABLE_MESSAGE);
        }
        return rules;
    }

    /**
     * Records one play in the profile's history in Catalog ({@code POST /api/v1/play-history};
     * docs/SPEC-R2.md sections 6.3 and 7.6). Called after a session starts.
     *
     * @param gameId              the game that was started
     * @param authorizationHeader the player's own "Bearer ..." header (it carries the profile)
     * @throws ApiException 503 if Catalog cannot record it (the caller logs this and carries on)
     */
    public void recordPlay(Long gameId, String authorizationHeader) {
        Map<String, Long> body = new LinkedHashMap<>();
        body.put("gameId", gameId);
        try {
            restClient.post().uri("/api/v1/play-history")
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException failure) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, CATALOG_UNAVAILABLE_MESSAGE);
        }
    }
}
