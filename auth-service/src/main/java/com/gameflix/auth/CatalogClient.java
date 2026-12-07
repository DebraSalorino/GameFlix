package com.gameflix.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;

/**
 * Auth's one call to the Catalog Service: delete a profile's favorites and play history before
 * the profile itself is deleted.
 *
 * <p>Where it sits: {@link ProfileService#delete} → <b>CatalogClient</b> → Catalog's
 * {@code DELETE /api/v1/profiles/{profileId}/library}, with the user's own token (Catalog only
 * deletes rows of that token's account).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.4 ("First asks Catalog ... If Catalog cannot be reached,
 * nothing is deleted") and 6.5; REQ-ACC-035.
 */
// @Component: Spring creates one shared instance and injects it where needed.
@Component
public class CatalogClient {

    private final RestClient restClient;

    /**
     * @param catalogBaseUrl for example http://localhost:8082, or http://catalog-service:8082 in Compose
     */
    // @Value: copies a property from application.properties into the parameter.
    public CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl) {
        // Short timeouts: a stuck Catalog makes the delete fail quickly with 503 instead of hanging.
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder()
                .baseUrl(catalogBaseUrl)
                .requestFactory(requestFactory)
                .build();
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

            // Pass on the request's correlation id and the browser's address (docs/SPEC-R2.md
            // section 3.2), as CorrelationIdFilter stored them for this request.
            HttpServletRequest current = currentRequest();
            if (current != null) {
                Object correlationId = current.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE);
                if (correlationId instanceof String id) {
                    call = call.header(CorrelationIdFilter.CORRELATION_ID_HEADER, id);
                }
                Object sourceIp = current.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE);
                if (sourceIp instanceof String ip) {
                    call = call.header(CorrelationIdFilter.FORWARDED_FOR_HEADER, ip);
                }
            }
            call.retrieve().toBodilessEntity();
        } catch (RestClientException catalogProblem) {
            // Unreachable, too slow, or an error answer: the profile must not be deleted.
            throw new CatalogUnavailableException();
        }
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
