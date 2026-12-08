package com.gameflix.subscription;

import com.gameflix.subscription.dto.AccessCheckResponse;
import com.gameflix.subscription.dto.AccessCondition;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The access explanation endpoint of run 34-access-explain, {@code GET /api/v1/access-check?gameId=}
 * in {@link AccessCheckController} (spec.md contract and AC-5; idea.md "Failure cases").
 *
 * <p>Where it sits: a "web slice" test, set up like {@link SessionHeartbeatControllerTest}.
 * {@code @WebMvcTest} starts only the web layer for {@link AccessCheckController}, the error advice
 * and the real security rules from {@link SecurityConfig}; {@link EntitlementService} is a mock, so
 * no database and no Catalog are needed. Tokens are signed with the service's own key (header kid
 * "k1").
 */
// @WebMvcTest: start only the web layer for AccessCheckController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(AccessCheckController.class)
@Import(SecurityConfig.class)
class AccessCheckControllerTest {

    private static final String ACCESS_CHECK = "/api/v1/access-check";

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

    // @MockitoBean: a Mockito mock of EntitlementService in the context; the real one needs the
    // database and Catalog.
    @MockitoBean
    private EntitlementService entitlementService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own current key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AccessCheckControllerTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Run 34, AC-5. Rule (spec.md contract: bearer token required). SECURITY.
     * Sends: GET /api/v1/access-check?gameId=5 with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void withoutToken_returns401() throws Exception {
        mockMvc.perform(get(ACCESS_CHECK).param("gameId", "5"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(entitlementService);
    }

    /**
     * Run 34, AC-5 (idea.md: an unknown or non-published game, for example a DRAFT one). Rule
     * (spec.md "Errors"): Catalog's 404 becomes 404 {"message":"Game not found"}.
     * Sends: GET /api/v1/access-check?gameId=99 with a USER token; the service throws
     * ApiException(404, "Game not found"), as it does when Catalog answers 404.
     * Expects: 404 with message "Game not found".
     */
    @Test
    void draftOrUnknownGame_returns404GameNotFound() throws Exception {
        String token = signToken("USER", 7L);
        when(entitlementService.explain(any(), eq(99L), eq("Bearer " + token)))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "Game not found"));

        mockMvc.perform(get(ACCESS_CHECK).param("gameId", "99").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Game not found"));
    }

    /**
     * Run 34, AC-5 (spec.md contract: 200 AccessCheckResponse; profileId not required). Rule: the
     * controller hands the token's user, the game id and the caller's own header to explain and
     * returns its answer as JSON.
     * Sends: GET /api/v1/access-check?gameId=5 with a USER token that has no profileId; the service
     * returns the idea.md example (allowed, five passed conditions).
     * Expects: 200 {"gameId":5,"allowed":true,"reasonCode":null,"conditions":[five entries]} with
     * the keys in order and their details; explain got game 5, the header, and a user without a
     * profile.
     */
    @Test
    void withToken_returns200WithFiveConditions() throws Exception {
        String token = signToken("USER", null);
        AccessCheckResponse answer = new AccessCheckResponse(5L, true, null, List.of(
                new AccessCondition("SUBSCRIPTION", true, "Active until December 31, 2026"),
                new AccessCondition("PLAN", true, "Premium covers this game"),
                new AccessCondition("AVAILABILITY", true, "In the catalog until December 21, 2026"),
                new AccessCondition("REGION", true, "Available in the United States"),
                new AccessCondition("SESSIONS", true, "1 of 2 in use")));
        when(entitlementService.explain(any(), eq(5L), eq("Bearer " + token))).thenReturn(answer);

        mockMvc.perform(get(ACCESS_CHECK).param("gameId", "5").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gameId").value(5))
                .andExpect(jsonPath("$.allowed").value(true))
                // doesNotExist also passes for a key whose value is null.
                .andExpect(jsonPath("$.reasonCode").doesNotExist())
                .andExpect(jsonPath("$.conditions.length()").value(5))
                .andExpect(jsonPath("$.conditions[0].key").value("SUBSCRIPTION"))
                .andExpect(jsonPath("$.conditions[0].passed").value(true))
                .andExpect(jsonPath("$.conditions[0].detail").value("Active until December 31, 2026"))
                .andExpect(jsonPath("$.conditions[1].key").value("PLAN"))
                .andExpect(jsonPath("$.conditions[2].key").value("AVAILABILITY"))
                .andExpect(jsonPath("$.conditions[3].key").value("REGION"))
                .andExpect(jsonPath("$.conditions[3].detail").value("Available in the United States"))
                .andExpect(jsonPath("$.conditions[4].key").value("SESSIONS"))
                .andExpect(jsonPath("$.conditions[4].detail").value("1 of 2 in use"));

        ArgumentCaptor<CurrentUser> user = ArgumentCaptor.forClass(CurrentUser.class);
        verify(entitlementService).explain(user.capture(), eq(5L), eq("Bearer " + token));
        assertEquals(42L, user.getValue().userId());
        assertNull(user.getValue().profileId());
    }

    /**
     * Run 34, AC-5 (spec.md contract: a denied answer is still 200, not 403). Rule: explain
     * reports; it does not refuse.
     * Sends: GET /api/v1/access-check?gameId=3 with a USER token; the service answers allowed
     * false, reasonCode TIER_TOO_LOW.
     * Expects: 200 with "allowed":false and "reasonCode":"TIER_TOO_LOW".
     */
    @Test
    void deniedAnswer_isStill200() throws Exception {
        String token = signToken("USER", 7L);
        AccessCheckResponse answer = new AccessCheckResponse(3L, false, "TIER_TOO_LOW", List.of(
                new AccessCondition("SUBSCRIPTION", true, "Active until December 31, 2026"),
                new AccessCondition("PLAN", false, "Premium does not include Ultimate games"),
                new AccessCondition("AVAILABILITY", true, "In the catalog until December 21, 2026"),
                new AccessCondition("REGION", true, "Available in the European Union"),
                new AccessCondition("SESSIONS", true, "0 of 2 in use")));
        when(entitlementService.explain(any(), eq(3L), eq("Bearer " + token))).thenReturn(answer);

        mockMvc.perform(get(ACCESS_CHECK).param("gameId", "3").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.reasonCode").value("TIER_TOO_LOW"))
                .andExpect(jsonPath("$.conditions[1].passed").value(false));
    }

    /**
     * Run 34. EDGE CASE. Rule (spec.md contract: gameId missing or not a number → 400).
     * Sends: GET /api/v1/access-check with no gameId, then with gameId=abc, both with a USER token.
     * Expects: 400 for both; the service is never called.
     */
    @Test
    void missingOrNonNumericGameId_returns400() throws Exception {
        String token = signToken("USER", 7L);

        mockMvc.perform(get(ACCESS_CHECK).header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(ACCESS_CHECK).param("gameId", "abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(entitlementService);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Signs a token shaped like the Auth Service's for user 42 in the US, with header kid "k1".
     *
     * @param role      "USER" or "ADMIN"
     * @param profileId the selected profile, or null for a token without one
     * @return the compact JWT string
     */
    private String signToken(String role, Long profileId) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject("42")
                .claim("role", role)
                .claim("region", "US")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(900));
        if (profileId != null) {
            // CurrentUser.from reads "profileId" (SPEC-R2 3.4).
            claims.claim("profileId", profileId);
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid".
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
