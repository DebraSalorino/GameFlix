package com.gameflix.auth;

import com.gameflix.auth.dto.AdminAccountResponse;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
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
import java.util.Base64;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may use {@code /api/v1/admin/accounts} and the status codes it answers with (run
 * 21-admin-accounts, spec.md AC-1 and AC-3; idea.md "Done when" 4; docs/SPEC-R2.md section 4.7;
 * rule E-7).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link AdminAccountController}, the {@link GlobalExceptionHandler} and the real security rules
 * from {@link SecurityConfig}; {@link AdminAccountService} is a mock, so no database is needed.
 * Requests go through the real security filters via MockMvc, carrying tokens signed with the
 * service's own key.
 */
// @WebMvcTest: start only the web layer for AdminAccountController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(AdminAccountController.class)
@Import(SecurityConfig.class)
class AdminAccountControllerSecurityTest {

    // The account id ("sub") in the signed tokens: the administrator's id.
    private static final Long TOKEN_SUBJECT = 42L;

    // A valid region change body.
    private static final String REGION_BODY = "{\"region\":\"UK\"}";

    // The example account of idea.md, as the service returns it.
    private static final AdminAccountResponse DEBRA = new AdminAccountResponse(12L, "debra_s",
            "debra@example.test", "US", "USER", "ACTIVE", 1L, null, Instant.parse("2026-09-01T10:00:00Z"));

    /**
     * Gives this test run its own random JWT secret, so no secret is written in the code, and the
     * one CORS origin Auth's SecurityConfig requires.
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
        // Auth's SecurityConfig also builds its CORS rules from this property.
        registry.add("gameflix.cors.allowed-origin", () -> "http://localhost:8081");
    }

    // @MockitoBean: a Mockito mock of AdminAccountService in the context; the real one needs the database.
    @MockitoBean
    private AdminAccountService adminAccountService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AdminAccountControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    // ------------------------------------------------------------------ USER and SERVICE: 403

    /**
     * Rule AC-3 (E-7; idea.md "Done when" 4): every account endpoint refuses a USER token.
     * Sends: search, get one, change region and unlock, each with a valid USER token.
     * Expects: 403 for each; the service is never called.
     */
    @Test
    void everyEndpoint_withUserToken_returns403() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request.header("Authorization", bearer("USER")))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(adminAccountService);
    }

    /**
     * Rule AC-3 (D-71): a SERVICE token is not an administrator either.
     * Sends: GET /api/v1/admin/accounts?query=ab with a valid SERVICE token.
     * Expects: 403; the service is never called.
     */
    @Test
    void search_withServiceToken_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/accounts").param("query", "ab").header("Authorization", bearer("SERVICE")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminAccountService);
    }

    // ------------------------------------------------------------------ no token: 401

    /**
     * Rule AC-3 (E-7): the account endpoints need a token.
     * Sends: search, get one, change region and unlock with no Authorization header.
     * Expects: 401 for each; the service is never called.
     */
    @Test
    void everyEndpoint_withoutToken_returns401() throws Exception {
        for (MockHttpServletRequestBuilder request : everyEndpoint()) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
        }

        verifyNoInteractions(adminAccountService);
    }

    // ------------------------------------------------------------------ ADMIN

    /**
     * Rule AC-1 (idea.md "Behavior" 1): an administrator searches; the answer is a JSON array of
     * accounts with their fields.
     * Sends: GET /api/v1/admin/accounts?query=ab with an ADMIN token; search("ab") returns debra_s.
     * Expects: 200; $[0].userId 12, $[0].username "debra_s", $[0].status "ACTIVE",
     * $[0].profileCount 1.
     */
    @Test
    void search_withAdminToken_returns200() throws Exception {
        when(adminAccountService.search("ab")).thenReturn(List.of(DEBRA));

        mockMvc.perform(get("/api/v1/admin/accounts").param("query", "ab").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(12))
                .andExpect(jsonPath("$[0].username").value("debra_s"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].profileCount").value(1));
    }

    /**
     * Rule AC-1 (spec.md contract): the service's refusal reaches the caller with its status and
     * message (GlobalExceptionHandler handles RequestRefusedException).
     * Sends: GET /api/v1/admin/accounts?query=a with an ADMIN token; search("a") throws
     * RequestRefusedException 400 "Enter at least 2 characters".
     * Expects: 400 {"message":"Enter at least 2 characters"}.
     */
    @Test
    void search_oneCharacter_returns400WithTheMessage() throws Exception {
        when(adminAccountService.search("a"))
                .thenThrow(new RequestRefusedException(HttpStatus.BAD_REQUEST, "Enter at least 2 characters"));

        mockMvc.perform(get("/api/v1/admin/accounts").param("query", "a").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Enter at least 2 characters"));
    }

    /**
     * Rule AC-1 (spec.md contract): an unknown account is 404 with the service's message.
     * Sends: GET /api/v1/admin/accounts/99 with an ADMIN token; getAccount(99) throws 404
     * "Account not found".
     * Expects: 404 {"message":"Account not found"}.
     */
    @Test
    void getAccount_unknown_returns404() throws Exception {
        when(adminAccountService.getAccount(99L))
                .thenThrow(new RequestRefusedException(HttpStatus.NOT_FOUND, "Account not found"));

        mockMvc.perform(get("/api/v1/admin/accounts/99").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Account not found"));
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 2): a region other than US, EU or UK is refused by Bean
     * Validation before the service runs.
     * Sends: PUT /api/v1/admin/accounts/12/region {"region":"XX"} with an ADMIN token.
     * Expects: 400 with $.errors.region; the service is never called.
     */
    @Test
    void changeRegion_unknownRegion_returns400() throws Exception {
        mockMvc.perform(put("/api/v1/admin/accounts/12/region").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"region\":\"XX\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.region").exists());

        verifyNoInteractions(adminAccountService);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 2): an administrator changes the region; the admin's id passed
     * to the service is the token's subject.
     * Sends: PUT /api/v1/admin/accounts/12/region {"region":"UK"} with an ADMIN token (sub 42).
     * Expects: 200 with $.userId 12; changeRegion(42, 12, "UK").
     */
    @Test
    void changeRegion_withAdminToken_returns200() throws Exception {
        AdminAccountResponse changed = new AdminAccountResponse(12L, "debra_s", "debra@example.test", "UK", "USER",
                "ACTIVE", 1L, null, Instant.parse("2026-09-01T10:00:00Z"));
        when(adminAccountService.changeRegion(TOKEN_SUBJECT, 12L, "UK")).thenReturn(changed);

        mockMvc.perform(put("/api/v1/admin/accounts/12/region").header("Authorization", bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(REGION_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(12))
                .andExpect(jsonPath("$.region").value("UK"));

        verify(adminAccountService).changeRegion(TOKEN_SUBJECT, 12L, "UK");
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 3): an administrator unlocks an account; no body comes back,
     * and the admin's id passed to the service is the token's subject.
     * Sends: POST /api/v1/admin/accounts/12/unlock with an ADMIN token (sub 42).
     * Expects: 204; unlock(42, 12).
     */
    @Test
    void unlock_withAdminToken_returns204() throws Exception {
        mockMvc.perform(post("/api/v1/admin/accounts/12/unlock").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNoContent());

        verify(adminAccountService).unlock(TOKEN_SUBJECT, 12L);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the four account requests of the contract, without a token */
    private static List<MockHttpServletRequestBuilder> everyEndpoint() {
        return List.of(
                get("/api/v1/admin/accounts").param("query", "ab"),
                get("/api/v1/admin/accounts/12"),
                put("/api/v1/admin/accounts/12/region").contentType(MediaType.APPLICATION_JSON).content(REGION_BODY),
                post("/api/v1/admin/accounts/12/unlock"));
    }

    /** @return "Bearer " and a valid token with the given role */
    private String bearer(String role) {
        return "Bearer " + signToken(role);
    }

    /**
     * Signs a token shaped exactly like the Auth Service's (docs/SPEC.md section 4).
     *
     * @param role "USER", "ADMIN" or "SERVICE"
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
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(jwtSecretKey));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
