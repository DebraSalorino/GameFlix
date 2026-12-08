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
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.Map;

/**
 * Auth's calls to the Subscription Service: collect its part of a data export (run 23), end the
 * user's sessions when the account is deleted, and delete its data when it is anonymized (run 24).
 *
 * <p>Where it sits: {@link DataExportService} → <b>SubscriptionClient</b> → Subscription's
 * {@code GET /api/v1/me/export}, with the user's own token (Subscription returns only that user's
 * rows). Built like {@link CatalogClient}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 (REQ-DAT-001 to 003).
 */
// @Component: Spring creates one shared instance and injects it where needed.
@Component
public class SubscriptionClient {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(SubscriptionClient.class);

    private final RestClient restClient;

    /**
     * @param subscriptionBaseUrl for example http://localhost:8083, or http://subscription-service:8083 in Compose
     */
    // @Value: copies a property into the parameter. @Autowired: with two constructors, Spring uses this one.
    @Autowired
    public SubscriptionClient(@Value("${gameflix.subscription.base-url}") String subscriptionBaseUrl) {
        this(subscriptionBaseUrl, RestClient.builder().requestFactory(timeouts()));
    }

    /**
     * Builds the client from a prepared builder; tests pass one bound to a fake server.
     *
     * @param subscriptionBaseUrl the Subscription address
     * @param builder             a RestClient builder (with its request factory already set)
     */
    SubscriptionClient(String subscriptionBaseUrl, RestClient.Builder builder) {
        this.restClient = builder.baseUrl(subscriptionBaseUrl).build();
    }

    /**
     * @return a request factory with short timeouts, so a stuck service fails fast with 503
     */
    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        return requestFactory;
    }

    /**
     * Subscription's part of the user's data export. {@code GET /api/v1/me/export}.
     *
     * @param accessToken the signed-in user's own access token
     * @return {@code {"subscriptions":[...],"invoices":[...],"sessions":[...]}}
     * @throws ExportUnavailableException if Subscription cannot be reached or answers with an error
     */
    public Map<String, Object> exportMyData(String accessToken) {
        try {
            RestClient.RequestHeadersSpec<?> call = restClient.get().uri("/api/v1/me/export")
                    // SECURITY: the user's own token, so Subscription returns only that user's rows.
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

            // Pass on the request's correlation id and the browser's address (SPEC-R2 3.2).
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
            return call.retrieve().body(new ParameterizedTypeReference<Map<String, Object>>() { });
        } catch (RestClientException subscriptionProblem) {
            // The log line names the kind of failure only: no token, no body.
            log.warn("Subscription did not give its part of a data export: {}",
                    subscriptionProblem.getClass().getSimpleName());
            throw new ExportUnavailableException(subscriptionProblem);
        }
    }

    /**
     * Ends all of the user's play sessions, part of a deletion request (docs/SPEC-R2.md 4.6).
     * {@code DELETE /api/v1/sessions}.
     *
     * @param accessToken the user's own access token
     * @throws DeletionUnavailableException if Subscription cannot be reached or answers with an error
     */
    public void endAllSessions(String accessToken) {
        try {
            restClient.delete().uri("/api/v1/sessions")
                    // SECURITY: the user's own token, so only that user's sessions end.
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException subscriptionProblem) {
            log.warn("Subscription did not end the sessions of a deletion: {}",
                    subscriptionProblem.getClass().getSimpleName());
            throw new DeletionUnavailableException(subscriptionProblem);
        }
    }

    /**
     * Deletes the user's play sessions and overrides when the account is anonymized.
     * {@code DELETE /api/v1/internal/users/{userId}/data}.
     *
     * @param serviceToken a 60-second SERVICE token (no user is signed in during the job, D-71)
     * @param userId       the account being anonymized
     * @throws DeletionUnavailableException if Subscription cannot be reached or answers with an error
     */
    public void deleteUserData(String serviceToken, Long userId) {
        try {
            restClient.delete().uri("/api/v1/internal/users/{userId}/data", userId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException subscriptionProblem) {
            log.warn("Subscription did not delete the data of user {}: {}", userId,
                    subscriptionProblem.getClass().getSimpleName());
            throw new DeletionUnavailableException(subscriptionProblem);
        }
    }

    /**
     * Whether a deleted account still has a renewing (ACTIVE) subscription, asked before it is
     * anonymized (run 24 review). {@code GET /api/v1/internal/users/{userId}/renewing-subscription}.
     *
     * @param serviceToken a 60-second SERVICE token for this user (D-71)
     * @param userId       the account
     * @return true when an ACTIVE subscription exists
     * @throws DeletionUnavailableException if Subscription cannot be reached or answers with an error
     */
    public boolean hasRenewingSubscription(String serviceToken, Long userId) {
        try {
            Map<String, Object> answer = restClient.get()
                    .uri("/api/v1/internal/users/{userId}/renewing-subscription", userId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return answer != null && Boolean.TRUE.equals(answer.get("renewing"));
        } catch (RestClientException subscriptionProblem) {
            log.warn("Subscription did not say whether user {} has a renewing plan: {}", userId,
                    subscriptionProblem.getClass().getSimpleName());
            throw new DeletionUnavailableException(subscriptionProblem);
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
