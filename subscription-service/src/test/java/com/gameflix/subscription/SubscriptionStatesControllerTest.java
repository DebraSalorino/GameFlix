package com.gameflix.subscription;

import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The two endpoints of run 15-subscription-states (spec.md contract, SubscriptionController;
 * docs/SPEC-R2.md sections 7.2 and 7.3): {@code POST /api/v1/subscriptions/current/cancel} and
 * {@code GET /api/v1/subscriptions/invoices}.
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link SubscriptionController}, the error advice and the real security rules from
 * {@link SecurityConfig}; {@link SubscriptionService} is a mock, so no database is needed.
 * Requests go through the real security filters via MockMvc with tokens signed by the service's
 * own key (header kid "k1").
 */
// @WebMvcTest: start only the web layer for SubscriptionController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(SubscriptionController.class)
@Import(SecurityConfig.class)
class SubscriptionStatesControllerTest {

    private static final Instant DEC_8 = Instant.parse("2026-12-08T12:00:00Z");
    private static final Instant DEC_31 = Instant.parse("2026-12-31T00:00:00Z");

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
    SubscriptionStatesControllerTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Run 15, AC-4. Rule (SPEC-R2 7.3): cancel answers 200 with the current subscription.
     * Sends: POST /api/v1/subscriptions/current/cancel with a USER token; the service returns a
     * CANCELED Premium subscription ending 2026-12-31.
     * Expects: 200 JSON with status "CANCELED", hasAccess true, canceledAt, paymentMethodStatus "OK".
     */
    @Test
    void cancel_withUserToken_returns200WithCanceledSubscription() throws Exception {
        when(subscriptionService.cancel(any())).thenReturn(canceledResponse());

        mockMvc.perform(post("/api/v1/subscriptions/current/cancel")
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.hasAccess").value(true))
                .andExpect(jsonPath("$.canceledAt").value("2026-12-08T12:00:00Z"))
                .andExpect(jsonPath("$.paymentMethodStatus").value("OK"));
    }

    /**
     * Run 15, AC-4. EDGE CASE. Rule (SPEC-R2 7.3): cancel on a subscription that is not ACTIVE is
     * 409 with the service's message.
     * Sends: POST /api/v1/subscriptions/current/cancel with a USER token; the service throws
     * ApiException 409 "Only an active subscription can be canceled".
     * Expects: 409 {"message":"Only an active subscription can be canceled"}.
     */
    @Test
    void cancel_notActive_returns409WithMessage() throws Exception {
        when(subscriptionService.cancel(any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "Only an active subscription can be canceled"));

        mockMvc.perform(post("/api/v1/subscriptions/current/cancel")
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Only an active subscription can be canceled"));
    }

    /**
     * Run 15, AC-2. Rule (SPEC-R2 7.2): the invoices endpoint returns the list as JSON.
     * Sends: GET /api/v1/subscriptions/invoices with a USER token; the service returns one INITIAL
     * invoice of 14.99 EUR, PAID.
     * Expects: 200 JSON array whose first item has kind "INITIAL", amount 14.99, currency "EUR",
     * outcome "PAID".
     */
    @Test
    void invoices_withUserToken_returns200Array() throws Exception {
        when(subscriptionService.listInvoices(any())).thenReturn(List.of(
                new InvoiceResponse(1L, "INITIAL", new BigDecimal("14.99"), "EUR", "PAID", DEC_8)));

        mockMvc.perform(get("/api/v1/subscriptions/invoices")
                        .header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].invoiceId").value(1))
                .andExpect(jsonPath("$[0].kind").value("INITIAL"))
                .andExpect(jsonPath("$[0].amount").value(14.99))
                .andExpect(jsonPath("$[0].currency").value("EUR"))
                .andExpect(jsonPath("$[0].outcome").value("PAID"));
    }

    /**
     * Run 15. SECURITY: both new endpoints need a token.
     * Sends: POST /api/v1/subscriptions/current/cancel and GET /api/v1/subscriptions/invoices with
     * no Authorization header.
     * Expects: 401 for both; the service is never called.
     */
    @Test
    void newEndpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(post("/api/v1/subscriptions/current/cancel"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/subscriptions/invoices"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(subscriptionService);
    }

    /**
     * Run 15. SECURITY (D-71): a SERVICE token cannot act as a user on the new endpoints.
     * Sends: both new endpoints with a valid SERVICE token.
     * Expects: 403 for both; the service is never called.
     */
    @Test
    void newEndpoints_withServiceToken_return403() throws Exception {
        String token = signToken("SERVICE");

        mockMvc.perform(post("/api/v1/subscriptions/current/cancel").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/subscriptions/invoices").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionService);
    }

    // ------------------------------------------------------------------ helpers

    /** @return a CANCELED Premium subscription ending 2026-12-31, canceled on Dec 8, as the service answers */
    private static CurrentSubscriptionResponse canceledResponse() {
        return new CurrentSubscriptionResponse(7L, "Premium", 2, "CANCELED", "MONTHLY", "EUR", DEC_31, 2,
                true, DEC_8, null, "OK", null);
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
