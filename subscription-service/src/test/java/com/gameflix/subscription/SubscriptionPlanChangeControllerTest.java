package com.gameflix.subscription;

import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.PendingChangeResponse;
import com.gameflix.subscription.dto.UpgradeDeclinedResponse;
import com.gameflix.subscription.dto.UpgradeQuoteResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The four endpoints of run 17-plan-changes (spec.md contract, SubscriptionController;
 * docs/SPEC-R2.md section 7.5): the upgrade quote, the upgrade, and scheduling or removing a
 * pending downgrade.
 *
 * <p>Where it sits: a "web slice" test, set up like {@link SubscriptionRenewalControllerTest}.
 * {@code @WebMvcTest} starts only the web layer for {@link SubscriptionController}, the error
 * advice and the real security rules from {@link SecurityConfig}; {@link SubscriptionService} is a
 * mock, so no database is needed. Tokens are signed with the service's own key (header kid "k1").
 */
// @WebMvcTest: start only the web layer for SubscriptionController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(SubscriptionController.class)
@Import(SecurityConfig.class)
class SubscriptionPlanChangeControllerTest {

    private static final String QUOTE = "/api/v1/subscriptions/current/upgrade-quote";
    private static final String UPGRADE = "/api/v1/subscriptions/current/upgrade";
    private static final String PENDING = "/api/v1/subscriptions/current/pending-change";
    private static final Instant DEC_31 = Instant.parse("2026-12-31T00:00:00Z");
    private static final String DECLINED_MESSAGE = "Your upgrade was not completed. Your plan has not changed.";

    /**
     * Gives this test run its own random JWT secret and the current key id "k1".
     *
     * @param registry where test-only property values are registered
     */
    // @DynamicPropertySource: sets properties before the application context starts.
    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        byte[] randomBytes = new byte[32];
        new SecureRandom().nextBytes(randomBytes);
        String base64Secret = Base64.getEncoder().encodeToString(randomBytes);
        registry.add("gameflix.jwt.secret", () -> base64Secret);
        registry.add("gameflix.jwt.key-id", () -> "k1");
    }

    // @MockitoBean: a Mockito mock of SubscriptionService in the context; the real one needs the database.
    @MockitoBean
    private SubscriptionService subscriptionService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own current key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    SubscriptionPlanChangeControllerTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Run 17, AC-1. Rule (SPEC-R2 7.5): the quote endpoint returns the prorated amount and currency.
     * Sends: GET .../upgrade-quote?planId=3 with a USER token; the service returns Ultimate 2.42 EUR.
     * Expects: 200 JSON planId 3, planName "Ultimate", proratedAmount 2.42, currency "EUR"; the
     * service got plan 3.
     */
    @Test
    void quote_returns200() throws Exception {
        when(subscriptionService.upgradeQuote(any(), eq(3L)))
                .thenReturn(new UpgradeQuoteResponse(3L, "Ultimate", new BigDecimal("2.42"), "EUR"));

        mockMvc.perform(get(QUOTE).param("planId", "3")
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planId").value(3))
                .andExpect(jsonPath("$.planName").value("Ultimate"))
                .andExpect(jsonPath("$.proratedAmount").value(2.42))
                .andExpect(jsonPath("$.currency").value("EUR"));
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): the service's 400 reaches the caller.
     * Sends: GET .../upgrade-quote?planId=1 with a USER token; the service throws ApiException 400
     * "Choose a higher plan to upgrade".
     * Expects: 400 {"message":"Choose a higher plan to upgrade"}.
     */
    @Test
    void quote_lowerPlan_returns400() throws Exception {
        when(subscriptionService.upgradeQuote(any(), eq(1L)))
                .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "Choose a higher plan to upgrade"));

        mockMvc.perform(get(QUOTE).param("planId", "1")
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Choose a higher plan to upgrade"));
    }

    /**
     * Run 17, AC-2. Rule (SPEC-R2 7.5): a paid upgrade answers 200 with the current subscription.
     * Sends: POST .../upgrade {"planId":3,"outcome":"PAID"} with a USER token; the service returns
     * the subscription on Ultimate.
     * Expects: 200 JSON planName "Ultimate", tierRank 3; the service got plan 3 and PAID.
     */
    @Test
    void upgrade_paid_returns200WithSubscription() throws Exception {
        when(subscriptionService.upgrade(any(), eq(3L), eq(PaymentOutcome.PAID)))
                .thenReturn(new CurrentSubscriptionResponse(7L, "Ultimate", 3, "ACTIVE", "MONTHLY", "EUR", DEC_31,
                        4, true, null, null, "OK", null));

        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3,\"outcome\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planName").value("Ultimate"))
                .andExpect(jsonPath("$.tierRank").value(3));
    }

    /**
     * Run 17, AC-2. Rule (SPEC-R2 7.5): a declined upgrade is still 200, with status DECLINED and
     * the message.
     * Sends: POST .../upgrade {"planId":3,"outcome":"DECLINED"} with a USER token; the service
     * returns UpgradeDeclinedResponse.
     * Expects: 200 {"status":"DECLINED","message":"Your upgrade was not completed. Your plan has not changed."}.
     */
    @Test
    void upgrade_declined_returns200WithMessage() throws Exception {
        when(subscriptionService.upgrade(any(), eq(3L), eq(PaymentOutcome.DECLINED)))
                .thenReturn(new UpgradeDeclinedResponse("DECLINED", DECLINED_MESSAGE));

        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3,\"outcome\":\"DECLINED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.message").value(DECLINED_MESSAGE));
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): the service's 409 reaches the caller.
     * Sends: POST .../upgrade {"planId":3,"outcome":"PAID"} with a USER token; the service throws
     * ApiException 409 "Only an active subscription can change plan".
     * Expects: 409 {"message":"Only an active subscription can change plan"}.
     */
    @Test
    void upgrade_notActive_returns409() throws Exception {
        when(subscriptionService.upgrade(any(), any(), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "Only an active subscription can change plan"));

        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3,\"outcome\":\"PAID\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Only an active subscription can change plan"));
    }

    /**
     * Run 17. EDGE CASE. Rule (contract: UpgradeRequest has @NotNull planId and outcome).
     * Sends: POST .../upgrade {"planId":3} and then {"outcome":"PAID"} with a USER token.
     * Expects: 400 for both; the service is never called.
     */
    @Test
    void upgrade_missingField_returns400() throws Exception {
        String token = signToken("USER");

        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): scheduling a downgrade answers the plan and the moment.
     * Sends: PUT .../pending-change {"planId":1} with a USER token; the service returns Essential
     * effective 2026-12-31T00:00Z.
     * Expects: 200 {"planName":"Essential","effectiveAt":"2026-12-31T00:00:00Z"}.
     */
    @Test
    void schedulePendingChange_returns200() throws Exception {
        when(subscriptionService.schedulePendingChange(any(), eq(1L)))
                .thenReturn(new PendingChangeResponse("Essential", DEC_31));

        mockMvc.perform(put(PENDING)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planName").value("Essential"))
                .andExpect(jsonPath("$.effectiveAt").value("2026-12-31T00:00:00Z"));
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): a downgrade to a plan that is not lower is 400.
     * Sends: PUT .../pending-change {"planId":3} with a USER token; the service throws ApiException
     * 400 "Choose a lower plan to schedule a downgrade".
     * Expects: 400 with that message.
     */
    @Test
    void schedulePendingChange_higherPlan_returns400() throws Exception {
        when(subscriptionService.schedulePendingChange(any(), eq(3L)))
                .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "Choose a lower plan to schedule a downgrade"));

        mockMvc.perform(put(PENDING)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Choose a lower plan to schedule a downgrade"));
    }

    /**
     * Run 17. EDGE CASE. Rule (contract: PendingChangeRequest has @NotNull planId).
     * Sends: PUT .../pending-change {} with a USER token.
     * Expects: 400; the service is never called.
     */
    @Test
    void schedulePendingChange_missingPlan_returns400() throws Exception {
        mockMvc.perform(put(PENDING)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): removing the pending change answers 204.
     * Sends: DELETE .../pending-change with a USER token.
     * Expects: 204; the service's cancelPendingChange was called.
     */
    @Test
    void cancelPendingChange_returns204() throws Exception {
        mockMvc.perform(delete(PENDING)
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isNoContent());

        verify(subscriptionService).cancelPendingChange(any());
    }

    /**
     * Run 17, AC-3. EDGE CASE. Rule (SPEC-R2 7.5): with nothing pending the DELETE is 404.
     * Sends: DELETE .../pending-change with a USER token; the service throws ApiException 404
     * "No pending plan change".
     * Expects: 404 {"message":"No pending plan change"}.
     */
    @Test
    void cancelPendingChange_none_returns404() throws Exception {
        doThrow(new ApiException(HttpStatus.NOT_FOUND, "No pending plan change"))
                .when(subscriptionService).cancelPendingChange(any());

        mockMvc.perform(delete(PENDING)
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No pending plan change"));
    }

    /**
     * Run 17. SECURITY: the four new endpoints need a token.
     * Sends: each endpoint with a valid body and no Authorization header.
     * Expects: 401 for each; the service is never called.
     */
    @Test
    void newEndpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(get(QUOTE).param("planId", "3"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(UPGRADE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3,\"outcome\":\"PAID\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put(PENDING)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete(PENDING))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 17. SECURITY (D-71): a SERVICE token cannot act as a user on the new endpoints.
     * Sends: each endpoint with a valid body and a valid SERVICE token.
     * Expects: 403 for each; the service is never called.
     */
    @Test
    void newEndpoints_withServiceToken_return403() throws Exception {
        String token = signToken("SERVICE");

        mockMvc.perform(get(QUOTE).param("planId", "3")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(UPGRADE)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":3,\"outcome\":\"PAID\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(PENDING)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(PENDING)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionService);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Signs a token shaped like the Auth Service's, with header kid "k1".
     *
     * @param role "USER", "ADMIN" or "SERVICE"
     * @return the compact JWT string
     */
    private String signToken(String role) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject("42")
                .claim("role", role)
                .claim("region", "EU")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(900))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid".
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
