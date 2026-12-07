package com.gameflix.catalog;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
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
 * Proves rule E-7 (docs/SPEC.md section 11): {@code /api/v1/admin/**} is restricted to role ADMIN
 * before any admin endpoint exists, so a USER token gets 403.
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer (the
 * controller, the exception handler and Spring Security with {@link SecurityConfig}); no database,
 * no JPA and no seed data, so it runs without MySQL (docs/SPEC.md section 9, D-37).
 * Requests go through the real security filters via MockMvc.
 */
// @WebMvcTest: start only the web layer for GameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(GameController.class)
@Import(SecurityConfig.class)
class AdminPathSecurityTest {

    /**
     * Gives this test run its own random JWT secret, so no secret is written in the code.
     * The value is a Base64 string of 32 random bytes, exactly like {@code openssl rand -base64 32}.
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
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AdminPathSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule E-7: a valid token with role USER is refused on an admin path.
     * Sends: GET /api/v1/admin/games with a correctly signed, unexpired USER token.
     * Expects: 403 Forbidden (authenticated, but not allowed).
     */
    @Test
    void adminPath_withUserToken_returns403() throws Exception {
        String userToken = signToken("USER");

        mockMvc.perform(get("/api/v1/admin/games").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    /**
     * Signs a token shaped exactly like the Auth Service's (docs/SPEC.md section 4).
     *
     * @param role "USER" or "ADMIN"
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
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(jwtSecretKey));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
