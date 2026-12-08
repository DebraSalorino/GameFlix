package com.gameflix.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.Map;

/**
 * Auth's calls to the Catalog Service: delete a profile's favorites and play history before the
 * profile itself is deleted, and collect Catalog's part of a data export (run 23).
 *
 * <p>Where it sits: {@link ProfileService#delete} → <b>CatalogClient</b> → Catalog's
 * {@code DELETE /api/v1/profiles/{profileId}/library}, with the user's own token (Catalog only
 * deletes rows of that token's account). {@link DataExportService} → <b>CatalogClient</b> →
 * {@code GET /api/v1/me/export}, also with the user's own token.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.4 ("First asks Catalog ... If Catalog cannot be reached,
 * nothing is deleted"), 4.6 and 6.5; REQ-ACC-035.
 */
// @Component: Spring creates one shared instance and injects it where needed.
@Component
public class CatalogClient {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(CatalogClient.class);

    private final RestClient restClient;

    /**
     * @param catalogBaseUrl for example http://localhost:8082, or http://catalog-service:8082 in Compose
     */
    // @Value: copies a property from application.properties into the parameter. @Autowired: with
    // two constructors, this is the one Spring uses.
    @Autowired
    public CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl) {
        this(catalogBaseUrl, RestClient.builder().requestFactory(timeouts()));
    }

    /**
     * Builds the client from a prepared builder; tests pass one bound to a fake server.
     *
     * @param catalogBaseUrl the Catalog address
     * @param builder        a RestClient builder (with its request factory already set)
     */
    CatalogClient(String catalogBaseUrl, RestClient.Builder builder) {
        this.restClient = builder.baseUrl(catalogBaseUrl).build();
    }

    /**
     * @return a request factory with short timeouts, so a stuck Catalog makes the delete fail
     *         quickly with 503 instead of hanging
     */
    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        return requestFactory;
    }

    /**
     * Deletes a profile's library in Catalog.
     *
     * @param accessToken the signed-in user's own access token
     * @param profileId   the profile about to be deleted
     * @throws CatalogUnavailableException if Catalog cannot be reached or answers with an error
     */
    public void deleteProfileLibrary(String accessToken, Long profileId) {
        try {
            RestClient.RequestHeadersSpec<?> call = restClient.delete()
                    .uri("/api/v1/profiles/{profileId}/library", profileId)
                    // SECURITY: the user's own token, so Catalog can only delete that account's rows.
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            withForwardedHeaders(call).retrieve().toBodilessEntity();
        } catch (RestClientException catalogProblem) {
            // Unreachable, too slow, or an error answer: the profile must not be deleted. The log
            // line tells "Catalog is down" apart from, say, a 401 during a key rotation; it holds
            // no token or body (run 14 review).
            String what = catalogProblem.getClass().getSimpleName();
            if (catalogProblem instanceof RestClientResponseException answered) {
                what = "HTTP " + answered.getStatusCode().value();
            }
            log.warn("Catalog refused or did not answer the library delete for profile {}: {}", profileId, what);
            throw new CatalogUnavailableException(catalogProblem);
        }
    }

    /**
     * Catalog's part of the user's data export (docs/SPEC-R2.md section 4.6).
     * {@code GET /api/v1/me/export}.
     *
     * @param accessToken the signed-in user's own access token
     * @return {@code {"favorites":[...],"playHistory":[...]}}
     * @throws ExportUnavailableException if Catalog cannot be reached or answers with an error
     */
    public Map<String, Object> exportMyData(String accessToken) {
        try {
            RestClient.RequestHeadersSpec<?> call = restClient.get().uri("/api/v1/me/export")
                    // SECURITY: the user's own token, so Catalog returns only that account's rows.
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            return withForwardedHeaders(call).retrieve().body(new ParameterizedTypeReference<Map<String, Object>>() { });
        } catch (RestClientException catalogProblem) {
            log.warn("Catalog did not give its part of a data export: {}", catalogProblem.getClass().getSimpleName());
            throw new ExportUnavailableException(catalogProblem);
        }
    }

    /**
     * Deletes the user's favorites and play history when the account is anonymized
     * (docs/SPEC-R2.md section 4.6). {@code DELETE /api/v1/internal/users/{userId}/data}.
     *
     * @param serviceToken a 60-second SERVICE token (no user is signed in during the job, D-71)
     * @param userId       the account being anonymized
     * @throws DeletionUnavailableException if Catalog cannot be reached or answers with an error
     */
    public void deleteUserData(String serviceToken, Long userId) {
        try {
            restClient.delete().uri("/api/v1/internal/users/{userId}/data", userId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException catalogProblem) {
            log.warn("Catalog did not delete the data of user {}: {}", userId, catalogProblem.getClass().getSimpleName());
            throw new DeletionUnavailableException(catalogProblem);
        }
    }

    /**
     * Passes on the request's correlation id and the browser's address (docs/SPEC-R2.md section
     * 3.2), as CorrelationIdFilter stored them for this request.
     *
     * @param call the call being built
     * @return the same call with the two headers, when there is a current request
     */
    private static RestClient.RequestHeadersSpec<?> withForwardedHeaders(RestClient.RequestHeadersSpec<?> call) {
        RestClient.RequestHeadersSpec<?> result = call;
        HttpServletRequest current = currentRequest();
        if (current != null) {
            Object correlationId = current.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE);
            if (correlationId instanceof String id) {
                result = result.header(CorrelationIdFilter.CORRELATION_ID_HEADER, id);
            }
            Object sourceIp = current.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE);
            if (sourceIp instanceof String ip) {
                result = result.header(CorrelationIdFilter.FORWARDED_FOR_HEADER, ip);
            }
        }
        return result;
    }

    /**
     * @return the browser request this thread is handling, or null outside a request
     */
    private static HttpServletRequest currentRequest() {
        // RequestContextHolder: Spring keeps the current request for the thread that handles it.
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
