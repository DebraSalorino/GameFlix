package com.gameflix.subscription;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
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
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The two endpoints of run 16-renewal-and-grace (spec.md contract, SubscriptionController;
 * docs/SPEC-R2.md section 7.4): {@code PUT /api/v1/subscriptions/current/simulated-payment-method}
 * and {@code POST /api/v1/subscriptions/current/payment-recovery}.
 *
 * <p>Where it sits: a "web slice" test, set up like {@link SubscriptionStatesControllerTest}.
 * {@code @WebMvcTest} starts only the web layer for {@link SubscriptionController}, the error
 * advice and the real security rules from {@link SecurityConfig}; {@link SubscriptionService} is a
 * mock, so no database is needed. Tokens are signed with the service's own key (header kid "k1").
 */
// @WebMvcTest: start only the web layer for SubscriptionController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(SubscriptionController.class)
@Import(SecurityConfig.class)
class SubscriptionRenewalControllerTest {

    private static final String PAYMENT_METHOD = "/api/v1/subscriptions/current/simulated-payment-method";
    private static final String RECOVERY = "/api/v1/subscriptions/current/payment-recovery";
    private static final Instant JAN_6 = Instant.parse("2027-01-06T12:00:00Z");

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
    SubscriptionRenewalControllerTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Run 16, AC-3. Rule (idea.md Behavior): PUT simulated-payment-method {"status":"FAILING"} → 200
     * with the current subscription.
     * Sends: PUT .../simulated-payment-method {"status":"FAILING"} with a USER token; the service
     * returns an ACTIVE subscription whose method is FAILING.
     * Expects: 200 JSON with paymentMethodStatus "FAILING" and status "ACTIVE"; the service got "FAILING".
     */
    @Test
    void setPaymentMethod_withUserToken_returns200() throws Exception {
        when(subscriptionService.setSimulatedPaymentMethod(any(), eq("FAILING")))
                .thenReturn(response("ACTIVE", true, "FAILING"));

        mockMvc.perform(put(PAYMENT_METHOD)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FAILING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentMethodStatus").value("FAILING"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    /**
     * Run 16, AC-3. EDGE CASE. Rule (contract): the service's 400 "Choose OK or FAILING" reaches
     * the caller.
     * Sends: PUT .../simulated-payment-method {"status":"BROKEN"} with a USER token; the service
     * throws ApiException 400 "Choose OK or FAILING".
     * Expects: 400 {"message":"Choose OK or FAILING"}.
     */
    @Test
    void setPaymentMethod_unknownValue_returns400() throws Exception {
        when(subscriptionService.setSimulatedPaymentMethod(any(), eq("BROKEN")))
                .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "Choose OK or FAILING"));

        mockMvc.perform(put(PAYMENT_METHOD)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BROKEN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Choose OK or FAILING"));
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4): POST payment-recovery {"outcome":"PAID"} → 200 with the
     * current subscription.
     * Sends: POST .../payment-recovery {"outcome":"PAID"} with a USER token; the service returns
     * an ACTIVE subscription with access.
     * Expects: 200 JSON with status "ACTIVE", hasAccess true, paymentMethodStatus "OK"; the service
     * got PaymentOutcome.PAID.
     */
    @Test
    void recovery_paid_returns200() throws Exception {
        when(subscriptionService.recoverPayment(any(), eq(PaymentOutcome.PAID)))
                .thenReturn(response("ACTIVE", true, "OK"));

        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.hasAccess").value(true))
                .andExpect(jsonPath("$.paymentMethodStatus").value("OK"));
    }

    /**
     * Run 16, AC-1. EDGE CASE. Rule (SPEC-R2 7.4): recovery when there is nothing to recover is 409
     * with the service's message.
     * Sends: POST .../payment-recovery {"outcome":"PAID"} with a USER token; the service throws
     * ApiException 409 "This subscription has no payment to recover".
     * Expects: 409 {"message":"This subscription has no payment to recover"}.
     */
    @Test
    void recovery_nothingToRecover_returns409() throws Exception {
        when(subscriptionService.recoverPayment(any(), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "This subscription has no payment to recover"));

        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This subscription has no payment to recover"));
    }

    /**
     * Run 16. EDGE CASE. Rule (contract: "missing or unknown outcome → 400 via the existing
     * validation/handler").
     * Sends: POST .../payment-recovery {"outcome":"MAYBE"}, then {}, with a USER token.
     * Expects: 400 for both; the service is never called.
     */
    @Test
    void recovery_unknownOrMissingOutcome_returns400() throws Exception {
        String token = signToken("USER");

        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 16. SECURITY: both new endpoints need a token.
     * Sends: both endpoints with a valid body and no Authorization header.
     * Expects: 401 for both; the service is never called.
     */
    @Test
    void newEndpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(put(PAYMENT_METHOD)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FAILING\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(RECOVERY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 16. SECURITY (D-71): a SERVICE token cannot act as a user on the new endpoints.
     * Sends: both endpoints with a valid body and a valid SERVICE token.
     * Expects: 403 for both; the service is never called.
     */
    @Test
    void newEndpoints_withServiceToken_return403() throws Exception {
        String token = signToken("SERVICE");

        mockMvc.perform(put(PAYMENT_METHOD)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FAILING\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionService);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param status              the subscription status
     * @param hasAccess           whether it gives access now
     * @param paymentMethodStatus "OK" or "FAILING"
     * @return a Premium MONTHLY EUR subscription ending 2027-01-06, as the service answers
     */
    private static CurrentSubscriptionResponse response(String status, boolean hasAccess, String paymentMethodStatus) {
        return new CurrentSubscriptionResponse(7L, "Premium", 2, status, "MONTHLY", "EUR", JAN_6, 2,
                hasAccess, null, null, paymentMethodStatus, null);
    }

    /**
     * Run 16 review. Rule: two changes to one subscription at the same moment (optimistic locking)
     * answer 409 with a plain message instead of a 500.
     * Sends: POST payment-recovery {"outcome":"PAID"} with a USER token; the service throws
     * ObjectOptimisticLockingFailureException.
     * Expects: 409 {"message":"This subscription changed at the same moment. Please try again."}.
     */
    @Test
    void recovery_concurrentChange_returns409() throws Exception {
        when(subscriptionService.recoverPayment(any(), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(Subscription.class, 12L));

        mockMvc.perform(post(RECOVERY)
                        .header("Authorization", "Bearer " + signToken("USER"))
                        .contentType("application/json")
                        .content("{\"outcome\":\"PAID\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This subscription changed at the same moment. Please try again."));
    }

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
