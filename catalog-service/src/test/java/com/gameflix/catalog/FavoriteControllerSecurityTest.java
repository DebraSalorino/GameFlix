package com.gameflix.catalog;

import com.gameflix.catalog.dto.FavoriteResponse;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may use {@code /api/v1/favorites} and the status codes and bodies it answers with
 * (run 13-favorites, spec.md AC-1 and AC-2; idea.md "Done when" 3; docs/SPEC-R2.md section 6.2).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link FavoriteController}, the {@link GlobalExceptionHandler} and the real security rules from
 * {@link SecurityConfig}; {@link FavoriteService} is a mock, so no database is needed. Requests go
 * through the real security filters via MockMvc, carrying tokens signed with the service's own
 * key and header kid "k1".
 */
// @WebMvcTest: start only the web layer for FavoriteController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(FavoriteController.class)
@Import(SecurityConfig.class)
class FavoriteControllerSecurityTest {

    // The account id ("sub") and the selected profile in the signed tokens.
    private static final Long USER_ID = 42L;
    private static final Long PROFILE_ID = 40L;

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

    // @MockitoBean: a Mockito mock of FavoriteService in the context; the real one needs the database.
    @MockitoBean
    private FavoriteService favoriteService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    FavoriteControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    // ------------------------------------------------------------------ who may call

    /**
     * Rule AC-2: the favorites need a token.
     * Sends: GET /api/v1/favorites with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void list_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/favorites"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(favoriteService);
    }

    /**
     * Rule AC-2: adding a favorite needs a token too.
     * Sends: PUT /api/v1/favorites/3 with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void add_withoutToken_returns401() throws Exception {
        mockMvc.perform(put("/api/v1/favorites/3"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(favoriteService);
    }

    /**
     * Rule AC-2 (D-71): a SERVICE token can never act as a user.
     * Sends: GET /api/v1/favorites with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void list_withServiceToken_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/favorites").header("Authorization", bearer("SERVICE", null)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(favoriteService);
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 5): a USER token with no selected profile gets 409 with the
     * fixed message (the service decides; the exception handler writes the body).
     * Sends: GET /api/v1/favorites with a USER token without profileId; the service throws
     * ProfileRequiredException.
     * Expects: 409 {"message":"Choose a profile first"}.
     */
    @Test
    void list_withoutProfile_returns409() throws Exception {
        when(favoriteService.list(any(CurrentUser.class))).thenThrow(new ProfileRequiredException());

        mockMvc.perform(get("/api/v1/favorites").header("Authorization", bearer("USER", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Choose a profile first"));
    }

    /**
     * Rule AC-2: the same 409 for adding without a profile.
     * Sends: PUT /api/v1/favorites/3 with a USER token without profileId; the service throws
     * ProfileRequiredException.
     * Expects: 409 {"message":"Choose a profile first"}.
     */
    @Test
    void add_withoutProfile_returns409() throws Exception {
        doThrow(new ProfileRequiredException()).when(favoriteService).add(any(CurrentUser.class), anyLong());

        mockMvc.perform(put("/api/v1/favorites/3").header("Authorization", bearer("USER", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Choose a profile first"));
    }

    // ------------------------------------------------------------------ with a profile

    /**
     * Rule AC-1 (idea.md "Behavior" 1): adding answers 204 and passes the caller from the token.
     * Sends: PUT /api/v1/favorites/3 with a USER token for user 42, profile 40.
     * Expects: 204; FavoriteService.add(CurrentUser(42, USER, US, 40), 3).
     */
    @Test
    void add_withProfile_returns204() throws Exception {
        mockMvc.perform(put("/api/v1/favorites/3").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isNoContent());

        verify(favoriteService).add(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID), 3L);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 3): removing answers 204.
     * Sends: DELETE /api/v1/favorites/3 with a USER token for user 42, profile 40.
     * Expects: 204; FavoriteService.remove(CurrentUser(42, USER, US, 40), 3).
     */
    @Test
    void remove_withProfile_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/favorites/3").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isNoContent());

        verify(favoriteService).remove(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID), 3L);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 2 and 4): the list is a JSON array of summaries with
     * "available".
     * Sends: GET /api/v1/favorites with a USER token, profile 40; the service returns game 3
     * (available) and game 4 (no longer available).
     * Expects: 200; [0].gameId 3, [0].title, [0].available true; [1].gameId 4, [1].available false.
     */
    @Test
    void list_withProfile_returnsArrayWithAvailable() throws Exception {
        when(favoriteService.list(new CurrentUser(USER_ID, "USER", "US", PROFILE_ID))).thenReturn(List.of(
                new FavoriteResponse(3L, "Ember Wastes Run", "Short.", "https://placehold.co/400x225",
                        List.of("Action"), 1, false, true),
                new FavoriteResponse(4L, "Gone Game", "Short.", "https://placehold.co/400x225",
                        List.of("Puzzle"), 2, false, false)));

        mockMvc.perform(get("/api/v1/favorites").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].gameId").value(3))
                .andExpect(jsonPath("$[0].title").value("Ember Wastes Run"))
                .andExpect(jsonPath("$[0].available").value(true))
                .andExpect(jsonPath("$[1].gameId").value(4))
                .andExpect(jsonPath("$[1].available").value(false));
    }

    /**
     * Rule (spec.md contract): an ADMIN token may use favorites like a USER.
     * Sends: GET /api/v1/favorites with an ADMIN token, profile 40; the service returns nothing.
     * Expects: 200 and an empty JSON array.
     */
    @Test
    void list_withAdminToken_returns200() throws Exception {
        when(favoriteService.list(any(CurrentUser.class))).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/favorites").header("Authorization", bearer("ADMIN", PROFILE_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 6): a hidden or unknown game cannot be favorited.
     * Sends: PUT /api/v1/favorites/99 with a USER token, profile 40; the service throws
     * GameNotFoundException.
     * Expects: 404 {"message":"Game not found"}.
     */
    @Test
    void add_hiddenOrUnknownGame_returns404() throws Exception {
        doThrow(new GameNotFoundException()).when(favoriteService).add(any(CurrentUser.class), anyLong());

        mockMvc.perform(put("/api/v1/favorites/99").header("Authorization", bearer("USER", PROFILE_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Game not found"));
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
