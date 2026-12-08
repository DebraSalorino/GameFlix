package com.gameflix.web;

import com.gameflix.web.dto.AccessCheck;
import com.gameflix.web.dto.ActiveSession;
import com.gameflix.web.dto.AdminSubscriptionView;
import com.gameflix.web.dto.AuditPage;
import com.gameflix.web.dto.CheckoutResult;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.Invoice;
import com.gameflix.web.dto.PendingChange;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.StartedSession;
import com.gameflix.web.dto.UpgradeQuote;
import com.gameflix.web.dto.UpgradeResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Calls the Subscription Service: plans, checkout, payment, current subscription, play sessions.
 *
 * <p>Where it sits: page controller → <b>SubscriptionClient</b> → Subscription Service (HTTP),
 * always with {@code Authorization: Bearer <token>} when the user is signed in.
 *
 * <p>Satisfies docs/SPEC.md section 8 ("RestClient, base URLs from SUBSCRIPTION_BASE_URL ... One
 * client class per service"; M-04, M-05, M-06).
 */
@Component
public class SubscriptionClient {

    private final RestClient restClient;

    /**
     * @param subscriptionBaseUrl for example http://localhost:8083, or http://subscription-service:8083
     * @param correlationHeaders adds the correlation and forwarded-for headers to every call
     */
    public SubscriptionClient(@Value("${gameflix.subscription.base-url}") String subscriptionBaseUrl,
            CorrelationHeadersInterceptor correlationHeaders) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        // A play request waits for Subscription, which itself may wait up to 5 seconds for Catalog.
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder()
                .baseUrl(subscriptionBaseUrl)
                .requestFactory(requestFactory)
                // Every call carries X-Correlation-Id and X-Forwarded-For (docs/SPEC-R2.md section 3.2).
                .requestInterceptor(correlationHeaders)
                .build();
    }

    /**
     * The three plans. {@code GET /api/v1/plans}. With a token the prices are in the account's
     * currency; without one, in USD.
     *
     * @param token the access token, or null when not signed in
     * @return the plans, cheapest first
     */
    public List<PlanInfo> listPlans(String token) {
        RestClient.RequestHeadersSpec<?> request = restClient.get().uri("/api/v1/plans");
        if (token != null) {
            request = request.header(HttpHeaders.AUTHORIZATION, bearer(token));
        }
        return request.retrieve().body(new ParameterizedTypeReference<List<PlanInfo>>() { });
    }

    /**
     * Why the user can or cannot play a game, without playing it (run 34).
     * {@code GET /api/v1/access-check?gameId=}.
     *
     * @param token  the user's access token
     * @param gameId the game
     * @return the decision and the five conditions
     */
    public AccessCheck accessCheck(String token, Long gameId) {
        return restClient.get().uri("/api/v1/access-check?gameId={gameId}", gameId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(AccessCheck.class);
    }

    /**
     * The user's active subscription. {@code GET /api/v1/subscriptions/current}.
     *
     * @param token the access token
     * @return the subscription, or empty when the service answers 404 "No active subscription"
     */
    public Optional<CurrentSubscription> currentSubscription(String token) {
        try {
            CurrentSubscription current = restClient.get().uri("/api/v1/subscriptions/current")
                    .header(HttpHeaders.AUTHORIZATION, bearer(token))
                    .retrieve()
                    .body(CurrentSubscription.class);
            return Optional.ofNullable(current);
        } catch (HttpClientErrorException.NotFound noSubscription) {
            // 404 is a normal answer here: the user simply has no plan yet.
            return Optional.empty();
        }
    }

    /**
     * Starts a checkout. {@code POST /api/v1/subscriptions/checkout}.
     *
     * @param token                  the access token
     * @param planId                 the chosen plan
     * @param interval               MONTHLY or ANNUAL
     * @param withdrawalAcknowledged whether the box was ticked
     * @return the PENDING subscription and the payment page URL
     * @throws HttpClientErrorException 400 (acknowledgement), 404 (plan) or 409 (already active)
     */
    public CheckoutResult checkout(String token, Long planId, String interval, boolean withdrawalAcknowledged) {
        // A Map with mixed value types (number, text, true/false) becomes the JSON body.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("planId", planId);
        body.put("interval", interval);
        body.put("withdrawalAcknowledged", withdrawalAcknowledged);
        return restClient.post().uri("/api/v1/subscriptions/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(CheckoutResult.class);
    }

    /**
     * Sends the simulated payment's result. {@code POST /api/v1/subscriptions/{id}/payment-confirmation}.
     *
     * @param token          the access token
     * @param subscriptionId the PENDING subscription
     * @param outcome        PAID or DECLINED
     * @throws HttpClientErrorException 403 (not the owner), 404 or 409 (not PENDING)
     */
    public void confirmPayment(String token, Long subscriptionId, String outcome) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("outcome", outcome);
        restClient.post().uri("/api/v1/subscriptions/{subscriptionId}/payment-confirmation", subscriptionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Asks to play a game: the Subscription Service runs the access decision. {@code POST /api/v1/sessions}.
     *
     * @param token  the access token
     * @param gameId the game
     * @return the new session (201)
     * @throws HttpClientErrorException 403 with a reason code, or 404 for an unknown game
     */
    public StartedSession startSession(String token, Long gameId, String device) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("gameId", gameId);
        // A short description of the browser, shown on the account page (run 18).
        body.put("device", device);
        return restClient.post().uri("/api/v1/sessions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(StartedSession.class);
    }

    /**
     * A heartbeat for a running session. {@code POST /api/v1/sessions/{sessionId}/heartbeat}
     * (docs/SPEC-R2.md section 7.6).
     *
     * @param token     the access token
     * @param sessionId the session
     * @return the JSON body of the 200 answer ({@code {"sessionId","lastSeenAt"}})
     * @throws HttpClientErrorException 403 (access lost), 409 (session ended), 401, 404
     */
    public String heartbeat(String token, Long sessionId) {
        return restClient.post().uri("/api/v1/sessions/{sessionId}/heartbeat", sessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(String.class);
    }

    /**
     * The user's active sessions, newest first. {@code GET /api/v1/sessions}.
     *
     * @param token the access token
     * @return the sessions
     */
    public List<ActiveSession> listSessions(String token) {
        return restClient.get().uri("/api/v1/sessions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(new ParameterizedTypeReference<List<ActiveSession>>() { });
    }

    /**
     * Ends one of the user's sessions. {@code DELETE /api/v1/sessions/{sessionId}}.
     *
     * @param token     the access token
     * @param sessionId the session
     */
    public void endSession(String token, Long sessionId) {
        restClient.delete().uri("/api/v1/sessions/{sessionId}", sessionId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Cancels the current subscription at the end of its period.
     * {@code POST /api/v1/subscriptions/current/cancel} (docs/SPEC-R2.md section 7.3).
     *
     * @param token the access token
     * @return the canceled subscription
     * @throws HttpClientErrorException 409 "Only an active subscription can be canceled"
     */
    public CurrentSubscription cancel(String token) {
        return restClient.post().uri("/api/v1/subscriptions/current/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(CurrentSubscription.class);
    }

    /**
     * Switches the simulated payment method. {@code PUT /api/v1/subscriptions/current/simulated-payment-method}.
     *
     * @param token  the access token
     * @param status "OK" or "FAILING"
     * @return the subscription afterwards
     */
    public CurrentSubscription setSimulatedPaymentMethod(String token, String status) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", status);
        return restClient.put().uri("/api/v1/subscriptions/current/simulated-payment-method")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(CurrentSubscription.class);
    }

    /**
     * Pays an overdue renewal (simulated). {@code POST /api/v1/subscriptions/current/payment-recovery}.
     *
     * @param token   the access token
     * @param outcome PAID or DECLINED
     * @return the subscription afterwards
     * @throws HttpClientErrorException 409 "This subscription has no payment to recover"
     */
    public CurrentSubscription recoverPayment(String token, String outcome) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("outcome", outcome);
        return restClient.post().uri("/api/v1/subscriptions/current/payment-recovery")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(CurrentSubscription.class);
    }

    /**
     * What an upgrade costs now. {@code GET /api/v1/subscriptions/current/upgrade-quote?planId=}.
     *
     * @param token  the access token
     * @param planId the higher plan
     * @return the quote
     * @throws HttpClientErrorException 400 (not higher), 404, 409 (not ACTIVE)
     */
    public UpgradeQuote upgradeQuote(String token, Long planId) {
        return restClient.get().uri("/api/v1/subscriptions/current/upgrade-quote?planId={planId}", planId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(UpgradeQuote.class);
    }

    /**
     * Upgrades now with a simulated payment. {@code POST /api/v1/subscriptions/current/upgrade}.
     *
     * @param token   the access token
     * @param planId  the higher plan
     * @param outcome PAID or DECLINED
     * @return "DECLINED" with a message, or the subscription's new status
     * @throws HttpClientErrorException 400, 404, 409
     */
    public UpgradeResult upgrade(String token, Long planId, String outcome) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("planId", planId);
        body.put("outcome", outcome);
        return restClient.post().uri("/api/v1/subscriptions/current/upgrade")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(UpgradeResult.class);
    }

    /**
     * Schedules a downgrade for the end of the period. {@code PUT /api/v1/subscriptions/current/pending-change}.
     *
     * @param token  the access token
     * @param planId the lower plan
     * @return the plan and when it takes effect
     * @throws HttpClientErrorException 400, 404, 409
     */
    public PendingChange schedulePendingChange(String token, Long planId) {
        Map<String, Long> body = new LinkedHashMap<>();
        body.put("planId", planId);
        return restClient.put().uri("/api/v1/subscriptions/current/pending-change")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(PendingChange.class);
    }

    /**
     * Removes the scheduled downgrade. {@code DELETE /api/v1/subscriptions/current/pending-change}.
     *
     * @param token the access token
     * @throws HttpClientErrorException 404 when there is none
     */
    public void cancelPendingChange(String token) {
        restClient.delete().uri("/api/v1/subscriptions/current/pending-change")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * The user's invoices, newest first. {@code GET /api/v1/subscriptions/invoices}.
     *
     * @param token the access token
     * @return the invoices
     */
    public List<Invoice> listInvoices(String token) {
        return restClient.get().uri("/api/v1/subscriptions/invoices")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(new ParameterizedTypeReference<List<Invoice>>() { });
    }

    /**
     * One account's subscription, invoices, sessions and overrides, for an administrator.
     * {@code GET /api/v1/admin/accounts/{userId}/subscription} (docs/SPEC-R2.md section 7.9).
     *
     * @param token  the administrator's access token
     * @param userId the account
     * @return the view (its subscription may be null)
     */
    public AdminSubscriptionView adminAccountView(String token, Long userId) {
        return restClient.get().uri("/api/v1/admin/accounts/{userId}/subscription", userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .body(AdminSubscriptionView.class);
    }

    /**
     * Cancels an account's subscription. {@code POST /api/v1/admin/accounts/{userId}/subscription/cancel}.
     *
     * @param token  the administrator's access token
     * @param userId the account
     * @throws HttpClientErrorException 409 when the subscription is not ACTIVE
     */
    public void adminCancelSubscription(String token, Long userId) {
        restClient.post().uri("/api/v1/admin/accounts/{userId}/subscription/cancel", userId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Lets one user play one game until a moment. {@code POST /api/v1/admin/overrides}.
     *
     * @param token     the administrator's access token
     * @param userId    the user
     * @param gameId    the game
     * @param reason    why, 5 to 200 characters
     * @param expiresAt when it stops counting (in the future)
     * @throws HttpClientErrorException 400 when a field breaks a rule
     */
    public void adminCreateOverride(String token, Long userId, Long gameId, String reason, Instant expiresAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("gameId", gameId);
        body.put("reason", reason);
        body.put("expiresAt", expiresAt.toString());
        restClient.post().uri("/api/v1/admin/overrides")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * @param token the access token
     * @return the Authorization header value, "Bearer " + token
     */
    private String bearer(String token) {
        return "Bearer " + token;
    }

    /**
     * One page (50 rows) of this service's audit log, newest first. {@code GET /api/v1/admin/audit}
     * (ADMIN only; docs/SPEC-R2.md section 3.2).
     *
     * @param token the administrator's access token
     * @param page  the page, from 0
     * @return the page
     */
    public AuditPage adminAudit(String token, int page) {
        return restClient.get().uri("/api/v1/admin/audit?page={page}&size=50", page)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(AuditPage.class);
    }
}
