package com.gameflix.web;

import com.gameflix.web.dto.FavoriteGame;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.PlayedGame;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Calls the Catalog Service: search games, one game, genre names. All three endpoints are public,
 * so no token is sent.
 *
 * <p>Where it sits: page controller → <b>CatalogClient</b> → Catalog Service (HTTP).
 *
 * <p>Satisfies docs/SPEC.md section 8 ("RestClient, base URLs from CATALOG_BASE_URL ... One client
 * class per service"; M-03).
 */
@Component
public class CatalogClient {

    private final RestClient restClient;

    /**
     * @param catalogBaseUrl for example http://localhost:8082, or http://catalog-service:8082 in Compose
     * @param correlationHeaders adds the correlation and forwarded-for headers to every call
     */
    public CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl,
            CorrelationHeadersInterceptor correlationHeaders) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder()
                .baseUrl(catalogBaseUrl)
                .requestFactory(requestFactory)
                // Every call carries X-Correlation-Id and X-Forwarded-For (docs/SPEC-R2.md section 3.2).
                .requestInterceptor(correlationHeaders)
                .build();
    }

    /**
     * Searches the catalog. {@code GET /api/v1/games}. Only filters that were filled in are sent,
     * because Catalog refuses an empty region or tier.
     *
     * @param q      title text, or null
     * @param genre  genre name, or null
     * @param tier   1 to 3, or null
     * @param region US, EU or UK, or null
     * @param page   page number from 0, or null for the first page
     * @return one page of games
     */
    public GamePage searchGames(String q, String genre, Integer tier, String region, Integer page) {
        return restClient.get()
                .uri(uriBuilder -> buildSearchUri(uriBuilder, q, genre, tier, region, page))
                .retrieve()
                .body(GamePage.class);
    }

    /**
     * One visible game. {@code GET /api/v1/games/{gameId}}.
     *
     * @param gameId the game's id
     * @return the details
     * @throws org.springframework.web.client.HttpClientErrorException 404 if missing or hidden
     */
    public GameDetail getGame(Long gameId) {
        return restClient.get().uri("/api/v1/games/{gameId}", gameId)
                .retrieve()
                .body(GameDetail.class);
    }

    /**
     * The selected profile's favorites, newest first. {@code GET /api/v1/favorites}
     * (docs/SPEC-R2.md section 6.2).
     *
     * @param token the access token (it must carry a profile)
     * @return the favorites
     * @throws org.springframework.web.client.HttpClientErrorException 409 "Choose a profile first"
     */
    public List<FavoriteGame> listFavorites(String token) {
        return restClient.get().uri("/api/v1/favorites")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<List<FavoriteGame>>() { });
    }

    /**
     * Adds a favorite. {@code PUT /api/v1/favorites/{gameId}} (repeating it changes nothing).
     *
     * @param token  the access token
     * @param gameId the game
     * @throws org.springframework.web.client.HttpClientErrorException 404 (not visible) or 409 (no profile)
     */
    public void addFavorite(String token, Long gameId) {
        restClient.put().uri("/api/v1/favorites/{gameId}", gameId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Removes a favorite. {@code DELETE /api/v1/favorites/{gameId}}.
     *
     * @param token  the access token
     * @param gameId the game
     * @throws org.springframework.web.client.HttpClientErrorException 409 (no profile)
     */
    public void removeFavorite(String token, Long gameId) {
        restClient.delete().uri("/api/v1/favorites/{gameId}", gameId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * The selected profile's play history, most recently played first. {@code GET /api/v1/play-history}.
     *
     * @param token the access token (it must carry a profile)
     * @return the history
     */
    public List<PlayedGame> listHistory(String token) {
        return restClient.get().uri("/api/v1/play-history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<List<PlayedGame>>() { });
    }

    /**
     * "Popular on GameFlix": up to four games. {@code GET /api/v1/games/popular} (public).
     *
     * @return the games
     */
    public List<GameSummary> popularGames() {
        return restClient.get().uri("/api/v1/games/popular")
                .retrieve()
                .body(new ParameterizedTypeReference<List<GameSummary>>() { });
    }

    /**
     * All genre names, A to Z. {@code GET /api/v1/genres}.
     *
     * @return the names
     */
    public List<String> listGenres() {
        // ParameterizedTypeReference: tells the JSON reader the list holds Strings (Java forgets
        // a List's element type at run time, so it must be spelled out this way).
        return restClient.get().uri("/api/v1/genres")
                .retrieve()
                .body(new ParameterizedTypeReference<List<String>>() { });
    }

    /**
     * Builds {@code /api/v1/games?...} with only the filters that have a value.
     *
     * @return the finished URI
     */
    private URI buildSearchUri(UriBuilder uriBuilder, String q, String genre, Integer tier, String region, Integer page) {
        uriBuilder.path("/api/v1/games");
        if (q != null && !q.isBlank()) {
            uriBuilder.queryParam("q", q);
        }
        if (genre != null && !genre.isBlank()) {
            uriBuilder.queryParam("genre", genre);
        }
        if (tier != null) {
            uriBuilder.queryParam("tier", tier);
        }
        if (region != null && !region.isBlank()) {
            uriBuilder.queryParam("region", region);
        }
        if (page != null) {
            uriBuilder.queryParam("page", page);
        }
        return uriBuilder.build();
    }
}
