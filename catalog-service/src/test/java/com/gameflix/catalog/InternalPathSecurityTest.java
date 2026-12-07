package com.gameflix.catalog;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves {@code /api/v1/internal/**} is reserved for role SERVICE before any internal endpoint
 * exists (run 04-key-ids-and-service-token, spec.md AC-5; docs/SPEC-R2.md section 3.5).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer and Spring
 * Security with {@link SecurityConfig}; no database. Requests go through the real security
 * filters via MockMvc, carrying tokens signed with the service's own key and header kid "k1".
 */
// @WebMvcTest: start only the web layer for GameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(GameController.class)
@Import(SecurityConfig.class)
class InternalPathSecurityTest {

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

    // @MockitoBean: put a Mockito mock of GameService into the context, because GameController
    // needs one and the real one would need the database.
    @MockitoBean
    private GameService gameService;

    // @MockitoBean: run 14 lets GameController serve /games/popular from PlayHistoryService, so
    // the web slice needs a stand-in for it too (it is never called here).
    @MockitoBean
    private PlayHistoryService playHistoryService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own current key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    InternalPathSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule AC-5: a USER token is refused on an internal path.
     * Sends: GET /api/v1/internal/x with a valid USER token (kid k1).
     * Expects: 403 Forbidden.
     */
    @Test
    void internalPath_withUserToken_returns403() throws Exception {
        String token = signToken("USER");

        mockMvc.perform(get("/api/v1/internal/x").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    /**
     * Rule AC-5: an ADMIN token is refused on an internal path too (admin is not a service).
     * Sends: GET /api/v1/internal/x with a valid ADMIN token (kid k1).
     * Expects: 403 Forbidden.
     */
    @Test
    void internalPath_withAdminToken_returns403() throws Exception {
        String token = signToken("ADMIN");

        mockMvc.perform(get("/api/v1/internal/x").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    /**
     * Rule AC-5: a SERVICE token passes security; no internal endpoint exists yet.
     * Sends: GET /api/v1/internal/x with a valid SERVICE token (kid k1).
     * Expects: 404 Not Found (not 401 or 403).
     */
    @Test
    void internalPath_withServiceToken_passesSecurityAndReturns404() throws Exception {
        String token = signToken("SERVICE");

        mockMvc.perform(get("/api/v1/internal/x").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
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
                .claim("region", "US")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(900))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid"
        // (fixture corrected in run 04, see work/done/04-key-ids-and-service-token/assumptions.md).
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /**
     * Rule (D-71, run 04 review): a SERVICE token works only on /api/v1/internal/**; it can never
     * act as a user on an ordinary signed-in endpoint.
     * Sends: GET /api/v1/games/1/access-rules with a SERVICE token.
     * Expects: 403.
     */
    @Test
    void serviceToken_onUserEndpoint_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/games/1/access-rules").header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isForbidden());
    }
}
