package com.gameflix.subscription;

import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.OverrideRequest;
import com.gameflix.subscription.dto.OverrideResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may use the administrator's subscription and override endpoints under
 * {@code /api/v1/admin}, the status codes they answer with, and that a subscription cannot be
 * edited (run 21-admin-accounts, spec.md AC-2 and AC-3; idea.md "Done when" 3 and 4;
 * docs/SPEC-R2.md section 7.9; REQ-ADM-023; rule E-7).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link AdminSubscriptionController}, the {@link GlobalExceptionHandler} and the real security
 * rules from {@link SecurityConfig}; {@link AdminSubscriptionService} is a mock, so no database is
 * needed. Requests go through the real security filters via MockMvc, carrying tokens signed with
 * the service's own key and header kid "k1".
 */
// @WebMvcTest: start only the web layer for AdminSubscriptionController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(AdminSubscriptionController.class)
@Import(SecurityConfig.class)
class AdminSubscriptionControllerSecurityTest {

    // The account id ("sub") in the signed tokens: the administrator's id.
    private static final Long TOKEN_SUBJECT = 1L;

    // The example override of idea.md.
    private static final String OVERRIDE_BODY = """
            {"userId":12,"gameId":9,"reason":"Goodwill after outage","expiresAt":"2026-12-20T00:00:00Z"}
            """;

    // The fixed refusal of REQ-ADM-023.
    private static final String NOT_EDITABLE =
            "Subscriptions cannot be edited. No price, payment outcome or billing date can be changed.";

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

    // @MockitoBean: a Mockito mock of AdminSubscriptionService in the context; the real one needs the database.
    @MockitoBean
    private AdminSubscriptionService adminSubscriptionService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AdminSubscriptionControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    // ------------------------------------------------------------------ USER: 403 everywhere

    /**
     * Rule AC-3 (E-7; idea.md "Done when" 4): every new endpoint refuses a USER token.
     * Sends: the account view, cancel, create override, list overrides and the refused PUT, each
     * with a valid USER token.
     * Expects: 403 for each; the service is never called.
     */
    @Test
    void everyEndpoint_withUserToken_returns403() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request.header("Authorization", bearer("USER")))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(adminSubscriptionService);
    }

    /**
     * Rule AC-3 (E-7): the new endpoints need a token.
     * Sends: the same five requests with no Authorization header.
     * Expects: 401 for each; the service is never called.
     */
    @Test
    void everyEndpoint_withoutToken_returns401() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
        }

        verifyNoInteractions(adminSubscriptionService);
    }

    // ------------------------------------------------------------------ ADMIN

    /**
     * Rule AC-2 (idea.md "Behavior", overrides): an administrator creates an override; the answer
     * is 201 with the new override, and the caller from the token is passed on.
     * Sends: POST /api/v1/admin/overrides with an ADMIN token and the example body.
     * Expects: 201; $.overrideId 70, $.createdBy 1; createOverride(CurrentUser(1, ADMIN, US), request).
     */
    @Test
    void createOverride_withAdminToken_returns201() throws Exception {
        when(adminSubscriptionService.createOverride(any(CurrentUser.class), any(OverrideRequest.class)))
                .thenReturn(new OverrideResponse(70L, 12L, 9L, "Goodwill after outage",
                        Instant.parse("2026-12-20T00:00:00Z"), 1L, Instant.parse("2026-12-08T12:00:00Z")));

        mockMvc.perform(post("/api/v1/admin/overrides").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(OVERRIDE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overrideId").value(70))
                .andExpect(jsonPath("$.createdBy").value(1));

        verify(adminSubscriptionService).createOverride(eq(new CurrentUser(TOKEN_SUBJECT, "ADMIN", "US", null)),
                any(OverrideRequest.class));
    }

    /**
     * Rule AC-2 (idea.md "Behavior": a reason under 5 characters is refused by Bean Validation).
     * Sends: POST /api/v1/admin/overrides with an ADMIN token and reason "abc".
     * Expects: 400 with $.errors.reason; the service is never called.
     */
    @Test
    void createOverride_shortReason_returns400() throws Exception {
        String body = OVERRIDE_BODY.replace("Goodwill after outage", "abc");

        mockMvc.perform(post("/api/v1/admin/overrides").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.reason").exists());

        verifyNoInteractions(adminSubscriptionService);
    }

    /**
     * Rule AC-2 (idea.md "Behavior": a missing expiresAt is refused by Bean Validation).
     * Sends: POST /api/v1/admin/overrides with an ADMIN token and no expiresAt.
     * Expects: 400 with $.errors.expiresAt; the service is never called.
     */
    @Test
    void createOverride_missingExpiry_returns400() throws Exception {
        String body = "{\"userId\":12,\"gameId\":9,\"reason\":\"Goodwill after outage\"}";

        mockMvc.perform(post("/api/v1/admin/overrides").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.expiresAt").exists());

        verifyNoInteractions(adminSubscriptionService);
    }

    /**
     * Rule AC-2 (idea.md "Behavior": GET /api/v1/admin/overrides?userId=12).
     * Sends: GET /api/v1/admin/overrides?userId=12 with an ADMIN token; listOverrides(12) returns one.
     * Expects: 200; $[0].overrideId 70.
     */
    @Test
    void listOverrides_withAdminToken_returns200() throws Exception {
        when(adminSubscriptionService.listOverrides(12L)).thenReturn(List.of(new OverrideResponse(70L, 12L, 9L,
                "Goodwill after outage", Instant.parse("2026-12-20T00:00:00Z"), 1L,
                Instant.parse("2026-12-08T12:00:00Z"))));

        mockMvc.perform(get("/api/v1/admin/overrides").param("userId", "12").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].overrideId").value(70));
    }

    /**
     * Rule AC-2 (SPEC-R2 7.9): an administrator cancels an account's subscription; the caller from
     * the token and the account id from the path are passed on.
     * Sends: POST /api/v1/admin/accounts/12/subscription/cancel with an ADMIN token; cancel returns
     * subscription 55, CANCELED.
     * Expects: 200; $.status "CANCELED"; cancel(CurrentUser(1, ADMIN, US), 12).
     */
    @Test
    void cancel_withAdminToken_returns200() throws Exception {
        when(adminSubscriptionService.cancel(any(CurrentUser.class), eq(12L)))
                .thenReturn(new CurrentSubscriptionResponse(55L, "Standard", 2, "CANCELED", "MONTHLY", "USD",
                        Instant.parse("2027-01-08T12:00:00Z"), 2, true, Instant.parse("2026-12-08T12:00:00Z"),
                        null, "VALID", null));

        mockMvc.perform(post("/api/v1/admin/accounts/12/subscription/cancel").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));

        verify(adminSubscriptionService).cancel(new CurrentUser(TOKEN_SUBJECT, "ADMIN", "US", null), 12L);
    }

    /**
     * Rule AC-3 (REQ-ADM-023): no endpoint edits a subscription; PUT is refused with the fixed
     * message and changes nothing.
     * Sends: PUT /api/v1/admin/accounts/1/subscription with an ADMIN token and a body that tries to
     * change the price.
     * Expects: 405 {"message":"Subscriptions cannot be edited. No price, payment outcome or billing
     * date can be changed."}; the service is never called.
     */
    @Test
    void putSubscription_withAdminToken_returns405AndChangesNothing() throws Exception {
        mockMvc.perform(put("/api/v1/admin/accounts/1/subscription").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"price\":0}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.message").value(NOT_EDITABLE));

        verifyNoInteractions(adminSubscriptionService);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the five requests of the contract, without a token */
    private static List<MockHttpServletRequestBuilder> everyEndpoint() {
        return List.of(
                get("/api/v1/admin/accounts/12/subscription"),
                post("/api/v1/admin/accounts/12/subscription/cancel"),
                post("/api/v1/admin/overrides").contentType(MediaType.APPLICATION_JSON).content(OVERRIDE_BODY),
                get("/api/v1/admin/overrides").param("userId", "12"),
                put("/api/v1/admin/accounts/12/subscription").contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    /** @return "Bearer " and a valid token with the given role */
    private String bearer(String role) {
        return "Bearer " + signToken(role);
    }

    /**
     * Signs a token shaped like the Auth Service's (docs/SPEC.md section 4), with header kid "k1".
     *
     * @param role "USER" or "ADMIN"
     * @return the compact JWT string
     */
    private String signToken(String role) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(TOKEN_SUBJECT))
                .claim("role", role)
                .claim("region", "US")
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
