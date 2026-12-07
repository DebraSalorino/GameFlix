package com.gameflix.catalog;

import com.gameflix.catalog.dto.PlayHistoryResponse;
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

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may use {@code /api/v1/play-history} and {@code /api/v1/profiles/{profileId}/library}
 * and the status codes and bodies they answer with (run 14-play-history, spec.md AC-1 and AC-3;
 * idea.md "Behavior" 1, 2, 4 and "Failure cases"; docs/SPEC-R2.md sections 6.3 and 6.5).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link PlayHistoryController}, the {@link GlobalExceptionHandler} and the real security rules
 * from {@link SecurityConfig}; {@link PlayHistoryService} is a mock, so no database is needed.
 * Requests go through the real security filters via MockMvc, carrying tokens signed with the
 * service's own key and header kid "k1".
 */
// @WebMvcTest: start only the web layer for PlayHistoryController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(PlayHistoryController.class)
@Import(SecurityConfig.class)
class PlayHistoryControllerSecurityTest {

    // The account id ("sub") and the selected profile in the signed tokens.
    private static final Long USER_ID = 42L;
    private static final Long PROFILE_ID = 40L;

    // The JSON body of a play: {"gameId":3}.
    private static final String PLAY_BODY = "{\"gameId\":3}";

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

    // @MockitoBean: a Mockito mock of PlayHistoryService in the context; the real one needs the database.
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
    PlayHistoryControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    // ------------------------------------------------------------------ who may call

    /**
     * Rule (spec.md contract, USER or ADMIN token): recording a play needs a token.
     * Sends: POST /api/v1/play-history {"gameId":3} with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void record_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/play-history").contentType(MediaType.APPLICATION_JSON).content(PLAY_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(playHistoryService);
    }

    /**
     * Rule (spec.md contract): the history list needs a token.
     * Sends: GET /api/v1/play-history with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void list_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/play-history"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(playHistoryService);
    }

    /**
     * Rule AC-3: the library delete needs a token.
     * Sends: DELETE /api/v1/profiles/41/library with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void deleteLibrary_withoutToken_returns401() throws Exception {
        mockMvc.perform(delete("/api/v1/profiles/41/library"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(playHistoryService);
    }

    /**
     * Rule (D-71): a SERVICE token can never act as a user.
     * Sends: POST /api/v1/play-history {"gameId":3} with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void record_withServiceToken_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/play-history").header("Authorization", bearer("SERVICE", null))
                        .contentType(MediaType.APPLICATION_JSON).content(PLAY_BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(playHistoryService);
    }

    /**
     * Rule (D-71): a SERVICE token cannot read a history.
     * Sends: GET /api/v1/play-history with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void list_withServiceToken_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/play-history").header("Authorization", bearer("SERVICE", null)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(playHistoryService);
    }

    /**
     * Rule AC-3 (D-71): a SERVICE token cannot delete a library.
     * Sends: DELETE /api/v1/profiles/41/library with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void deleteLibrary_withServiceToken_returns403() throws Exception {
        mockMvc.perform(delete("/api/v1/profiles/41/library").header("Authorization", bearer("SERVICE", null)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(playHistoryService);
    }

    // ------------------------------------------------------------------ record and list

    /**
     * Rule AC-1 (idea.md "Behavior" 1): recording a play answers 204 and passes the caller from
     * the token and the game id from the JSON body.
     * Sends: POST /api/v1/play-history {"gameId":3} with a USER token for user 42, profile 40.
     * Expects: 204; PlayHistoryService.recordPlay(CurrentUser(42, USER, US, 40), 3).
     */
    @Test
    void record_withProfile_returns204() throws Exception {
        mockMvc.perform(post("/api/v1/play-history").header("Authorization", bearer("USER", PROFILE_ID))
                        .contentType(MediaType.APPLICATION_JSON).content(PLAY_BODY))
                .andExpect(status().isNoContent());

        verify(playHistoryService).recordPlay(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID), 3L);
    }

    /**
     * Rule AC-1 (idea.md "Failure cases"): no selected profile → 409 with the fixed message.
     * Sends: POST /api/v1/play-history {"gameId":3} with a USER token without profileId; the
     * service throws ProfileRequiredException.
     * Expects: 409 {"message":"Choose a profile first"}.
     */
    @Test
    void record_withoutProfile_returns409() throws Exception {
        doThrow(new ProfileRequiredException()).when(playHistoryService).recordPlay(any(CurrentUser.class), anyLong());

        mockMvc.perform(post("/api/v1/play-history").header("Authorization", bearer("USER", null))
                        .contentType(MediaType.APPLICATION_JSON).content(PLAY_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Choose a profile first"));
    }

    /**
     * Rule (spec.md contract, recordPlay): an unknown game → 404.
     * Sends: POST /api/v1/play-history {"gameId":3} with a USER token, profile 40; the service
     * throws GameNotFoundException.
     * Expects: 404 {"message":"Game not found"}.
     */
    @Test
    void record_unknownGame_returns404() throws Exception {
        doThrow(new GameNotFoundException()).when(playHistoryService).recordPlay(any(CurrentUser.class), anyLong());

        mockMvc.perform(post("/api/v1/play-history").header("Authorization", bearer("USER", PROFILE_ID))
                        .contentType(MediaType.APPLICATION_JSON).content(PLAY_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Game not found"));
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 2): the history is a JSON array with lastPlayedAt, playCount
     * and available.
     * Sends: GET /api/v1/play-history with a USER token, profile 40; the service returns game 3
     * (2 plays, available) and game 4 (1 play, no longer available).
     * Expects: 200; [0].gameId 3, [0].title, [0].coverImage, [0].lastPlayedAt
     * "2026-12-08T12:00:00Z", [0].playCount 2, [0].available true; [1].available false.
     */
    @Test
    void list_withProfile_returnsArray() throws Exception {
        when(playHistoryService.list(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID))).thenReturn(List.of(
                new PlayHistoryResponse(3L, "Ember Wastes Run", "https://placehold.co/400x225",
                        Instant.parse("2026-12-08T12:00:00Z"), 2, true),
                new PlayHistoryResponse(4L, "Gone Game", "https://placehold.co/400x225",
                        Instant.parse("2026-12-01T09:30:00Z"), 1, false)));

        mockMvc.perform(get("/api/v1/play-history").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].gameId").value(3))
                .andExpect(jsonPath("$[0].title").value("Ember Wastes Run"))
                .andExpect(jsonPath("$[0].coverImage").value("https://placehold.co/400x225"))
                .andExpect(jsonPath("$[0].lastPlayedAt").value("2026-12-08T12:00:00Z"))
                .andExpect(jsonPath("$[0].playCount").value(2))
                .andExpect(jsonPath("$[0].available").value(true))
                .andExpect(jsonPath("$[1].gameId").value(4))
                .andExpect(jsonPath("$[1].available").value(false));
    }

    /**
     * Rule AC-1 (idea.md "Failure cases"): listing without a profile → 409.
     * Sends: GET /api/v1/play-history with a USER token without profileId; the service throws
     * ProfileRequiredException.
     * Expects: 409 {"message":"Choose a profile first"}.
     */
    @Test
    void list_withoutProfile_returns409() throws Exception {
        when(playHistoryService.list(any(CurrentUser.class))).thenThrow(new ProfileRequiredException());

        mockMvc.perform(get("/api/v1/play-history").header("Authorization", bearer("USER", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Choose a profile first"));
    }

    /**
     * Rule (spec.md contract): an ADMIN token may use the history like a USER.
     * Sends: GET /api/v1/play-history with an ADMIN token, profile 40; the service returns nothing.
     * Expects: 200 and an empty JSON array.
     */
    @Test
    void list_withAdminToken_returns200() throws Exception {
        when(playHistoryService.list(any(CurrentUser.class))).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/play-history").header("Authorization", bearer("ADMIN", PROFILE_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ------------------------------------------------------------------ library delete

    /**
     * Rule AC-3 (idea.md "Behavior" 4): the library delete answers 204 and passes the caller from
     * the token (whose user id limits what is deleted) and the profile id from the path.
     * Sends: DELETE /api/v1/profiles/41/library with a USER token for user 42, profile 40.
     * Expects: 204; PlayHistoryService.deleteLibrary(CurrentUser(42, USER, US, 40), 41).
     */
    @Test
    void deleteLibrary_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/profiles/41/library").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isNoContent());

        verify(playHistoryService).deleteLibrary(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID), 41L);
    }

    /**
     * Rule AC-4: Auth forwards the user's token, which may carry no selected profile; the delete
     * still runs (it does not need a selected profile).
     * Sends: DELETE /api/v1/profiles/41/library with a USER token for user 42 without profileId.
     * Expects: 204; PlayHistoryService.deleteLibrary(CurrentUser(42, USER, US, null), 41).
     */
    @Test
    void deleteLibrary_withoutSelectedProfile_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/profiles/41/library").header("Authorization", bearer("USER", null)))
                .andExpect(status().isNoContent());

        verify(playHistoryService).deleteLibrary(new CurrentUser(USER_ID, "USER", "US", null), 41L);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param role      "USER", "ADMIN" or "SERVICE"
     * @param profileId the selected profile, or null for a token without one
     * @return the Authorization header value "Bearer <jwt>"
     */
    private String bearer(String role, Long profileId) {
        return "Bearer " + signToken(role, profileId);
    }

    /**
     * Signs a token shaped like the Auth Service's (docs/SPEC.md section 4; SPEC-R2 3.4), with
     * header kid "k1".
     *
     * @param role      "USER", "ADMIN" or "SERVICE"
     * @param profileId the "profileId" claim, left out when null
     * @return the compact JWT string
     */
    private String signToken(String role, Long profileId) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(USER_ID))
                .claim("role", role)
                .claim("region", "US")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(900));
        if (profileId != null) {
            claims.claim("profileId", profileId);
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid".
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
