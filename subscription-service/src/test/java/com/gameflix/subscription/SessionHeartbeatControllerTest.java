package com.gameflix.subscription;

import com.gameflix.subscription.dto.HeartbeatResponse;
import com.gameflix.subscription.dto.StartedSessionResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The session endpoints of run 18-sessions-and-heartbeat (spec.md contract, SessionController;
 * docs/SPEC-R2.md section 7.6): {@code POST /api/v1/sessions} with a device,
 * {@code POST /api/v1/sessions/{sessionId}/heartbeat} and {@code DELETE /api/v1/sessions}.
 *
 * <p>Where it sits: a "web slice" test, set up like {@link SubscriptionRenewalControllerTest}.
 * {@code @WebMvcTest} starts only the web layer for {@link SessionController}, the error advice and
 * the real security rules from {@link SecurityConfig}; {@link EntitlementService} is a mock, so no
 * database and no Catalog are needed. Tokens are signed with the service's own key (header kid
 * "k1") and, for a USER, carry the selected profile in the "profileId" claim.
 */
// @WebMvcTest: start only the web layer for SessionController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(SessionController.class)
@Import(SecurityConfig.class)
class SessionHeartbeatControllerTest {

    private static final String SESSIONS = "/api/v1/sessions";
    private static final String HEARTBEAT = "/api/v1/sessions/7/heartbeat";
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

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
    SessionHeartbeatControllerTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Run 18, AC-2. Rule (SPEC-R2 7.6): the start passes the body's device on and the 201 body
     * carries heartbeatIntervalSeconds 60.
     * Sends: POST /api/v1/sessions {"gameId":3,"device":"Chrome on macOS"} with a USER token whose
     * profileId is 7; the service returns session 11.
     * Expects: 201 with sessionId 11 and heartbeatIntervalSeconds 60; the service got game 3,
     * device "Chrome on macOS", the caller's own header and a CurrentUser with profileId 7.
     */
    @Test
    void start_withDevice_returns201WithHeartbeatInterval() throws Exception {
        String token = signToken("USER", 7L);
        when(entitlementService.startSession(any(), eq(3L), eq("Chrome on macOS"), eq("Bearer " + token)))
                .thenReturn(new StartedSessionResponse(11L, 3L, "Ember Wastes Run", NOW, 60));

        mockMvc.perform(post(SESSIONS)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":3,\"device\":\"Chrome on macOS\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId").value(11))
                .andExpect(jsonPath("$.heartbeatIntervalSeconds").value(60));

        ArgumentCaptor<CurrentUser> user = ArgumentCaptor.forClass(CurrentUser.class);
        verify(entitlementService).startSession(user.capture(), eq(3L), eq("Chrome on macOS"), eq("Bearer " + token));
        assertEquals(7L, user.getValue().profileId());
    }

    /**
     * Run 18. EDGE CASE. Rule (contract StartSessionRequest: device @Size(max = 200)).
     * Sends: POST /api/v1/sessions with gameId 3 and a device of 201 characters, USER token.
     * Expects: 400; the service is never called.
     */
    @Test
    void start_deviceTooLong_returns400() throws Exception {
        String device = "x".repeat(201);

        mockMvc.perform(post(SESSIONS)
                        .header("Authorization", "Bearer " + signToken("USER", 7L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gameId\":3,\"device\":\"" + device + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(entitlementService);
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6): a heartbeat whose checks pass answers 200
     * {"sessionId","lastSeenAt"}.
     * Sends: POST /api/v1/sessions/7/heartbeat with a USER token; the service returns (7, NOW).
     * Expects: 200 {"sessionId":7,"lastSeenAt":"2026-12-08T12:00:00Z"}; the service got session 7
     * and the caller's own header.
     */
    @Test
    void heartbeat_returns200WithLastSeen() throws Exception {
        String token = signToken("USER", 7L);
        when(entitlementService.heartbeat(any(), eq(7L), eq("Bearer " + token)))
                .thenReturn(new HeartbeatResponse(7L, NOW));

        mockMvc.perform(post(HEARTBEAT).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(7))
                .andExpect(jsonPath("$.lastSeenAt").value("2026-12-08T12:00:00Z"));
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6): a heartbeat that fails a condition answers 403
     * {"reasonCode","message"}.
     * Sends: POST /api/v1/sessions/7/heartbeat with a USER token; the service throws
     * PlayDeniedException NO_SUBSCRIPTION "Subscribe to play this game.".
     * Expects: 403 with reasonCode "NO_SUBSCRIPTION" and that message.
     */
    @Test
    void heartbeat_denied_returns403WithReasonCode() throws Exception {
        when(entitlementService.heartbeat(any(), eq(7L), any()))
                .thenThrow(new PlayDeniedException(ReasonCode.NO_SUBSCRIPTION, "Subscribe to play this game."));

        mockMvc.perform(post(HEARTBEAT).header("Authorization", "Bearer " + signToken("USER", 7L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reasonCode").value("NO_SUBSCRIPTION"))
                .andExpect(jsonPath("$.message").value("Subscribe to play this game."));
    }

    /**
     * Run 18, AC-1. Rule (SPEC-R2 7.6): an ended or stale session answers 409 with the message.
     * Sends: POST /api/v1/sessions/7/heartbeat with a USER token; the service throws ApiException
     * 409 "This session has ended".
     * Expects: 409 {"message":"This session has ended"}.
     */
    @Test
    void heartbeat_ended_returns409() throws Exception {
        when(entitlementService.heartbeat(any(), eq(7L), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "This session has ended"));

        mockMvc.perform(post(HEARTBEAT).header("Authorization", "Bearer " + signToken("USER", 7L)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This session has ended"));
    }

    /**
     * Run 18, AC-3. Rule (SPEC-R2 7.6): DELETE /api/v1/sessions (no id) ends all of the caller's
     * sessions and answers 204.
     * Sends: DELETE /api/v1/sessions with a USER token.
     * Expects: 204; entitlementService.endAllSessions called with the caller (user 42).
     */
    @Test
    void deleteAll_returns204_andEndsAll() throws Exception {
        mockMvc.perform(delete(SESSIONS).header("Authorization", "Bearer " + signToken("USER", 7L)))
                .andExpect(status().isNoContent());

        ArgumentCaptor<CurrentUser> user = ArgumentCaptor.forClass(CurrentUser.class);
        verify(entitlementService).endAllSessions(user.capture());
        assertEquals(42L, user.getValue().userId());
    }

    /**
     * Run 18. SECURITY: the new endpoints need a token.
     * Sends: POST heartbeat and DELETE /api/v1/sessions with no Authorization header.
     * Expects: 401 for both; the service is never called.
     */
    @Test
    void newEndpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(post(HEARTBEAT)).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(SESSIONS)).andExpect(status().isUnauthorized());

        verifyNoInteractions(entitlementService);
    }

    /**
     * Run 18. SECURITY (D-71): a SERVICE token cannot act as a user on the new endpoints.
     * Sends: POST heartbeat and DELETE /api/v1/sessions with a valid SERVICE token.
     * Expects: 403 for both; the service is never called.
     */
    @Test
    void newEndpoints_withServiceToken_return403() throws Exception {
        String token = signToken("SERVICE", null);

        mockMvc.perform(post(HEARTBEAT).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(SESSIONS).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        verifyNoInteractions(entitlementService);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Signs a token shaped like the Auth Service's, with header kid "k1".
     *
     * @param role      "USER", "ADMIN" or "SERVICE"
     * @param profileId the selected profile, or null for a token without one
     * @return the compact JWT string
     */
    private String signToken(String role, Long profileId) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject("42")
                .claim("role", role)
                .claim("region", "EU")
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
