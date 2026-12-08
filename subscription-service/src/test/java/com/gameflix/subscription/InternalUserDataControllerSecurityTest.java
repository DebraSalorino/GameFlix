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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may call {@code DELETE /api/v1/internal/users/{userId}/data} on Subscription (run
 * 24-account-deletion, spec.md AC-4; idea.md "Done when" 3; docs/SPEC-R2.md sections 3.5 and
 * 7.9; REQ-DAT-013 and 015).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link InternalUserDataController} and the real security rules from {@link SecurityConfig};
 * {@link UserDataService} is a mock, so no database is needed. Tokens are signed with the
 * service's own key and header kid "k1", as in the other security tests.
 */
// @WebMvcTest: start only the web layer for InternalUserDataController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(InternalUserDataController.class)
@Import(SecurityConfig.class)
class InternalUserDataControllerSecurityTest {

    // The account whose data is removed: the path id and the token's subject.
    private static final Long USER_ID = 12L;
    private static final String PATH = "/api/v1/internal/users/12/data";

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

    // @MockitoBean: a Mockito mock of UserDataService in the context; the real one needs the database.
    @MockitoBean
    private UserDataService userDataService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    InternalUserDataControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule AC-4 (spec.md contract): a SERVICE token (as Auth signs it for the anonymization job)
     * may delete the data, and the service receives the id from the path.
     * Sends: DELETE /api/v1/internal/users/12/data with a SERVICE token.
     * Expects: 204; deleteUserData(12) called.
     */
    @Test
    void delete_withServiceToken_returns204() throws Exception {
        mockMvc.perform(delete(PATH).header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isNoContent());

        verify(userDataService).deleteUserData(USER_ID);
    }

    /**
     * Rule (SPEC-R2 3.5: the SERVICE token's subject is the user the call is about; run 24
     * review): a token minted for user 12 cannot delete another user's data.
     * Sends: DELETE /api/v1/internal/users/99/data with a SERVICE token whose subject is 12.
     * Expects: 403; the service is never called.
     */
    @Test
    void delete_serviceTokenForAnotherUser_returns403() throws Exception {
        mockMvc.perform(delete("/api/v1/internal/users/99/data").header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isForbidden());

        verify(userDataService, never()).deleteUserData(any());
    }

    /**
     * Rule AC-4 (D-71): a USER token can never delete account data, even its own.
     * Sends: DELETE /api/v1/internal/users/12/data with a USER token for account 12.
     * Expects: 403; the service is never called.
     */
    @Test
    void delete_withUserToken_returns403() throws Exception {
        mockMvc.perform(delete(PATH).header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userDataService);
    }

    /**
     * Rule AC-4 (D-71): an administrator is not a service either.
     * Sends: DELETE /api/v1/internal/users/12/data with an ADMIN token.
     * Expects: 403; the service is never called.
     */
    @Test
    void delete_withAdminToken_returns403() throws Exception {
        mockMvc.perform(delete(PATH).header("Authorization", "Bearer " + signToken("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(userDataService);
    }

    /**
     * Rule AC-4: the internal delete needs a token.
     * Sends: DELETE /api/v1/internal/users/12/data with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void delete_withoutToken_returns401() throws Exception {
        mockMvc.perform(delete(PATH))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(userDataService);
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
