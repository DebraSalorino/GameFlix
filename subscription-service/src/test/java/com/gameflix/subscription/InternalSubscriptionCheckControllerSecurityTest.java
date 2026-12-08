package com.gameflix.subscription;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security and behaviour of {@code GET /api/v1/internal/users/{userId}/renewing-subscription}
 * (run 24 review): only a SERVICE token for that same user may ask.
 *
 * <p>Where it sits: a "web slice" test, like InternalUserDataControllerSecurityTest.
 */
// @WebMvcTest: start only the web layer for InternalSubscriptionCheckController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(InternalSubscriptionCheckController.class)
@Import(SecurityConfig.class)
class InternalSubscriptionCheckControllerSecurityTest {

    // The account whose data is removed: the path id and the token's subject.
    private static final Long USER_ID = 12L;
    private static final String PATH = "/api/v1/internal/users/12/renewing-subscription";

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
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    InternalSubscriptionCheckControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule (run 24 review): Auth's job may ask whether the account still has a renewing plan.
     * Sends: GET .../users/12/renewing-subscription with a SERVICE token for user 12; the service
     * answers true.
     * Expects: 200 {"renewing":true}.
     */
    @Test
    void check_withServiceToken_answers() throws Exception {
        when(subscriptionService.hasRenewingSubscription(USER_ID)).thenReturn(true);

        mockMvc.perform(get(PATH).header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewing").value(true));
    }

    /**
     * Rule (SPEC-R2 3.5): a SERVICE token minted for user 12 cannot ask about user 99.
     * Sends: GET .../users/99/renewing-subscription with a SERVICE token for user 12.
     * Expects: 403; the service is never asked.
     */
    @Test
    void check_serviceTokenForAnotherUser_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/internal/users/99/renewing-subscription")
                        .header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isForbidden());

        verify(subscriptionService, never()).hasRenewingSubscription(any());
    }

    /**
     * Rule (D-71): a USER token cannot use the internal path.
     * Sends: the same GET with a USER token for user 12.
     * Expects: 403.
     */
    @Test
    void check_withUserToken_returns403() throws Exception {
        mockMvc.perform(get(PATH).header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isForbidden());
    }

    /**
     * Signs a token shaped like the Auth Service's, with header kid "k1". A SERVICE token has no
     * region claim, exactly like {@code TokenService.issueServiceToken} in Auth.
     *
     * @param role "USER", "ADMIN" or "SERVICE"
     * @return the compact JWT string
     */
    private String signToken(String role) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(USER_ID))
                .claim("role", role)
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(60));
        // Only user tokens carry a region.
        if (!"SERVICE".equals(role)) {
            claims.claim("region", "US");
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid".
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
