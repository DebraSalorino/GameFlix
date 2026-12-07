package com.gameflix.catalog;

import com.gameflix.catalog.dto.AdminGameDetail;
import com.gameflix.catalog.dto.AdminGamePageResponse;
import com.gameflix.catalog.dto.AdminGameRequest;
import com.gameflix.catalog.dto.TierEntryRequest;
import com.gameflix.catalog.dto.TierEntryResponse;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may use {@code /api/v1/admin/games} and {@code /api/v1/admin/tier-schedule}, and the
 * status codes and bodies they answer with (run 20-admin-catalog, spec.md AC-3 and AC-4; idea.md
 * "Done when" 3 and 4; docs/SPEC-R2.md section 6.6; rule E-7).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link AdminGameController}, the {@link GlobalExceptionHandler} and the real security rules from
 * {@link SecurityConfig}; {@link AdminGameService} is a mock, so no database is needed. Requests go
 * through the real security filters via MockMvc, carrying tokens signed with the service's own key
 * and header kid "k1".
 */
// @WebMvcTest: start only the web layer for AdminGameController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(AdminGameController.class)
@Import(SecurityConfig.class)
class AdminGameControllerSecurityTest {

    // The account id ("sub") in the signed tokens.
    private static final Long USER_ID = 1L;

    // A valid create body: the example game of idea.md.
    private static final String VALID_BODY = """
            {"title":"Frost Harbor","slug":"frost-harbor","shortDescription":"A quiet puzzle.",
             "longDescription":"A quiet puzzle in a frozen port.","publisher":"Northwind",
             "developer":"Northwind Studio","releaseDate":"2026-11-01",
             "coverImage":"https://placehold.co/400x225","genres":["Puzzle"],
             "permittedRegions":["US","EU"],"licenseStart":"2026-01-01T00:00:00Z",
             "licenseEnd":"2027-12-31T00:00:00Z","initialTier":2}
            """;

    // A valid tier-entry body.
    private static final String TIER_BODY = """
            {"tierRank":1,"effectiveFrom":"2027-01-15T00:00:00Z"}
            """;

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

    // @MockitoBean: a Mockito mock of AdminGameService in the context; the real one needs the database.
    @MockitoBean
    private AdminGameService adminGameService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AdminGameControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    // ------------------------------------------------------------------ USER: 403 everywhere

    /**
     * Rule AC-4 (E-7; idea.md "Done when" 4): every admin endpoint refuses a USER token.
     * Sends: each of the ten admin requests (list, get, create, update, status, delist, delete
     * game, add tier entry, change tier entry, delete tier entry) with a valid USER token.
     * Expects: 403 for each; the service is never called.
     */
    @Test
    void everyEndpoint_withUserToken_returns403() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request.header("Authorization", bearer("USER")))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(adminGameService);
    }

    /**
     * Rule AC-4 (D-71): a SERVICE token is not an administrator either.
     * Sends: GET /api/v1/admin/games with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void list_withServiceToken_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/games").header("Authorization", bearer("SERVICE")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminGameService);
    }

    // ------------------------------------------------------------------ no token: 401

    /**
     * Rule AC-4 (E-7): the admin endpoints need a token.
     * Sends: GET /api/v1/admin/games, POST /api/v1/admin/games and
     * DELETE /api/v1/admin/tier-schedule/30 with no Authorization header.
     * Expects: 401 for each; the service is never called.
     */
    @Test
    void someEndpoints_withoutToken_return401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/games"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/games").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/admin/tier-schedule/30"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(adminGameService);
    }

    // ------------------------------------------------------------------ ADMIN

    /**
     * Rule AC-1 (SPEC-R2 6.6, POST games): an administrator creates a game; the answer is 201
     * with the new game, and the caller from the token is passed on.
     * Sends: POST /api/v1/admin/games with an ADMIN token and the Frost Harbor body.
     * Expects: 201; $.gameId 7, $.status "DRAFT"; createGame(CurrentUser(1, ADMIN, US), request).
     */
    @Test
    void create_withAdminToken_returns201() throws Exception {
        when(adminGameService.createGame(any(CurrentUser.class), any(AdminGameRequest.class)))
                .thenReturn(detail("DRAFT"));

        mockMvc.perform(post("/api/v1/admin/games").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gameId").value(7))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        verify(adminGameService).createGame(eq(new CurrentUser(USER_ID, "ADMIN", "US", null)),
                any(AdminGameRequest.class));
    }

    /**
     * Rule (idea.md Constraints): the slug must match ^[a-z0-9]+(-[a-z0-9]+)*$ (Bean Validation).
     * Sends: POST /api/v1/admin/games with an ADMIN token and slug "Frost Harbor".
     * Expects: 400 with $.errors.slug; the service is never called.
     */
    @Test
    void create_invalidSlug_returns400() throws Exception {
        String body = VALID_BODY.replace("\"slug\":\"frost-harbor\"", "\"slug\":\"Frost Harbor\"");

        mockMvc.perform(post("/api/v1/admin/games").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.slug").exists());

        verifyNoInteractions(adminGameService);
    }

    /**
     * Rule (spec.md contract: size 1..50; run 20 review): a page size or page number out of range
     * is the caller's mistake, 400, never a server error.
     * Sends: GET /api/v1/admin/games?size=0, then ?size=51, then ?page=-1, with an ADMIN token.
     * Expects: 400 each time; the service is never called.
     */
    @Test
    void list_sizeOrPageOutOfRange_returns400() throws Exception {
        for (String query : List.of("size=0", "size=51", "page=-1")) {
            mockMvc.perform(get("/api/v1/admin/games?" + query).header("Authorization", bearer("ADMIN")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(adminGameService);
    }

    /**
     * Rule AC-3 (REQ-ADM-012; idea.md "Failure cases"): games are never deleted.
     * Sends: DELETE /api/v1/admin/games/7 with an ADMIN token.
     * Expects: 405 {"message":"Games cannot be deleted. Archive the game instead."}; the service
     * is never called.
     */
    @Test
    void deleteGame_withAdminToken_returns405() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/games/7").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.message").value("Games cannot be deleted. Archive the game instead."));

        verifyNoInteractions(adminGameService);
    }

    /**
     * Rule AC-3 (spec.md contract, RequestRefusedException): a refusal from the service becomes
     * that status with its message.
     * Sends: POST /api/v1/admin/games with an ADMIN token; the service throws
     * RequestRefusedException(409, "That slug is already in use").
     * Expects: 409 {"message":"That slug is already in use"}.
     */
    @Test
    void create_duplicateSlug_returns409WithMessage() throws Exception {
        when(adminGameService.createGame(any(CurrentUser.class), any(AdminGameRequest.class)))
                .thenThrow(new RequestRefusedException(HttpStatus.CONFLICT, "That slug is already in use"));

        mockMvc.perform(post("/api/v1/admin/games").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("That slug is already in use"));
    }

    /**
     * Rule AC-2 (spec.md contract): changing an entry in effect is 409 with the fixed message.
     * Sends: PUT /api/v1/admin/tier-schedule/30 with an ADMIN token; the service throws
     * RequestRefusedException(409, "A tier change that has taken effect cannot be changed").
     * Expects: 409 with that message.
     */
    @Test
    void updateTierEntry_inEffect_returns409WithMessage() throws Exception {
        when(adminGameService.updateTierEntry(any(CurrentUser.class), eq(30L), any(TierEntryRequest.class)))
                .thenThrow(new RequestRefusedException(HttpStatus.CONFLICT,
                        "A tier change that has taken effect cannot be changed"));

        mockMvc.perform(put("/api/v1/admin/tier-schedule/30").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(TIER_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A tier change that has taken effect cannot be changed"));
    }

    /**
     * Rule AC-2 (SPEC-R2 6.6): adding a future tier entry answers 201.
     * Sends: POST /api/v1/admin/games/7/tier-schedule with an ADMIN token and tier 1 at
     * 2027-01-15T00:00:00Z.
     * Expects: 201; $.tierRank 1.
     */
    @Test
    void addTierEntry_withAdminToken_returns201() throws Exception {
        when(adminGameService.addTierEntry(any(CurrentUser.class), eq(7L), any(TierEntryRequest.class)))
                .thenReturn(new TierEntryResponse(30L, 1, Instant.parse("2027-01-15T00:00:00Z")));

        mockMvc.perform(post("/api/v1/admin/games/7/tier-schedule").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(TIER_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tierRank").value(1));
    }

    /**
     * Rule AC-2 (SPEC-R2 6.6): removing a future tier entry answers 204.
     * Sends: DELETE /api/v1/admin/tier-schedule/30 with an ADMIN token.
     * Expects: 204; deleteTierEntry(admin, 30) called.
     */
    @Test
    void deleteTierEntry_withAdminToken_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/tier-schedule/30").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNoContent());

        verify(adminGameService).deleteTierEntry(any(CurrentUser.class), eq(30L));
    }

    /**
     * Rule (SPEC-R2 6.6, GET list): an administrator gets the list, 200.
     * Sends: GET /api/v1/admin/games with an ADMIN token; the service returns an empty page.
     * Expects: 200; $.totalElements 0.
     */
    @Test
    void list_withAdminToken_returns200() throws Exception {
        when(adminGameService.listGames(0, 20)).thenReturn(new AdminGamePageResponse(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/v1/admin/games").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    /**
     * Rule (SPEC-R2 6.6, GET one): an unknown game is 404.
     * Sends: GET /api/v1/admin/games/99 with an ADMIN token; the service throws GameNotFoundException.
     * Expects: 404 {"message":"Game not found"}.
     */
    @Test
    void getGame_unknown_returns404() throws Exception {
        when(adminGameService.getGame(anyLong())).thenThrow(new GameNotFoundException());

        mockMvc.perform(get("/api/v1/admin/games/99").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Game not found"));
    }

    // ------------------------------------------------------------------ helpers

    /** @return the ten admin requests of the contract, each with a body where it needs one */
    private static List<MockHttpServletRequestBuilder> everyEndpoint() {
        return List.of(
                get("/api/v1/admin/games"),
                get("/api/v1/admin/games/7"),
                post("/api/v1/admin/games").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY),
                put("/api/v1/admin/games/7").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY),
                post("/api/v1/admin/games/7/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PUBLISHED\"}"),
                post("/api/v1/admin/games/7/delist"),
                delete("/api/v1/admin/games/7"),
                post("/api/v1/admin/games/7/tier-schedule").contentType(MediaType.APPLICATION_JSON).content(TIER_BODY),
                put("/api/v1/admin/tier-schedule/30").contentType(MediaType.APPLICATION_JSON).content(TIER_BODY),
                delete("/api/v1/admin/tier-schedule/30"));
    }

    /** @return a detail record for game 7 with the given status */
    private static AdminGameDetail detail(String status) {
        return new AdminGameDetail(7L, "Frost Harbor", "frost-harbor", "A quiet puzzle.",
                "A quiet puzzle in a frozen port.", "Northwind", "Northwind Studio", LocalDate.of(2026, 11, 1),
                "https://placehold.co/400x225", List.of("Puzzle"), List.of("EU", "US"),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-12-31T00:00:00Z"), status, 2,
                List.of(new TierEntryResponse(30L, 2, Instant.parse("2026-12-08T12:00:00Z"))));
    }

    /**
     * @param role "USER", "ADMIN" or "SERVICE"
     * @return the Authorization header value "Bearer <jwt>"
     */
    private String bearer(String role) {
        return "Bearer " + signToken(role);
    }

    /**
     * Signs a token shaped like the Auth Service's (docs/SPEC.md section 4), with header kid "k1".
     *
     * @param role "USER", "ADMIN" or "SERVICE"
     * @return the compact JWT string
     */
    private String signToken(String role) {
        Instant issuedAt = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(USER_ID))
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
