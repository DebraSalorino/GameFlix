package com.gameflix.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.Mockito.verify;
import com.gameflix.auth.dto.AuditPageResponse;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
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

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves {@code GET /api/v1/admin/audit} is for administrators only (run 03-audit-and-correlation,
 * AC-4; SPEC-R2 section 3.2; REQ-ADM-024).
 *
 * <p>Where it sits: a web slice test. {@code @WebMvcTest} starts only the web layer for
 * {@link AuditController} plus the real security rules from {@link SecurityConfig}; the service is
 * a mock, so no database is needed. Auth gains the {@code /api/v1/admin/**} ADMIN rule in this
 * run and maps the token's {@code role} claim to {@code ROLE_<role>}. Requests go through the real security filters via MockMvc.
 */
// @WebMvcTest: start only the web layer for AuditController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(AuditController.class)
@Import(SecurityConfig.class)
class AuditControllerSecurityTest {

    /**
     * Gives this test run its own random JWT secret, so no secret is written in the code,
     * and the one CORS origin Auth's SecurityConfig requires.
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

    // @MockitoBean: a Mockito mock of AuditService in the context; the real one needs the database.
    @MockitoBean
    private AuditService auditService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    AuditControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /** Makes the mocked service return an empty page for any page and size. */
    @BeforeEach
    void stubService() {
        when(auditService.listPage(anyInt(), anyInt()))
                .thenReturn(new AuditPageResponse(List.of(), 0, 50, 0L, 0));
    }

    /**
     * Rule AC-4: the audit log needs a token.
     * Sends: GET /api/v1/admin/audit with no Authorization header.
     * Expects: 401 Unauthorized.
     */
    @Test
    void audit_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Rule AC-4: a USER may not read the audit log.
     * Sends: GET /api/v1/admin/audit with a valid USER token.
     * Expects: 403 Forbidden.
     */
    @Test
    void audit_withUserToken_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit").header("Authorization", "Bearer " + signToken("USER")))
                .andExpect(status().isForbidden());
    }

    /**
     * Rule AC-4: an ADMIN reads the audit log.
     * Sends: GET /api/v1/admin/audit?page=0&size=50 with a valid ADMIN token.
     * Expects: 200 OK.
     */
    @Test
    void audit_withAdminToken_returns200() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit").param("page", "0").param("size", "50")
                        .header("Authorization", "Bearer " + signToken("ADMIN")))
                .andExpect(status().isOk());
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

    /**
     * Rule (SPEC-R2 3.2): with no parameters the first page of 50 is asked for.
     * Sends: GET /api/v1/admin/audit with an ADMIN token and no page or size.
     * Expects: 200 and AuditService.listPage(0, 50).
     */
    @Test
    void audit_withoutParameters_asksForFirstPageOf50() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit").header("Authorization", "Bearer " + signToken("ADMIN")))
                .andExpect(status().isOk());

        verify(auditService).listPage(0, 50);
    }

    /**
     * EDGE CASE: a page size above 50 is refused.
     * Sends: GET /api/v1/admin/audit?size=51 with an ADMIN token.
     * Expects: 400 {"message":"Invalid input",...}.
     */
    @Test
    void audit_withSizeAbove50_returns400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit").param("size", "51")
                        .header("Authorization", "Bearer " + signToken("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid input"));
    }

    /**
     * Rule (D-71, run 04 review): a SERVICE token cannot act as a user in the Auth Service.
     * Sends: GET /api/users/me with a SERVICE token.
     * Expects: 403 (refused by security before any controller).
     */
    @Test
    void serviceToken_onUserEndpoint_returns403() throws Exception {
        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + signToken("SERVICE")))
                .andExpect(status().isForbidden());
    }

    /**
     * Run 07 review. Rule (D-71): a SERVICE token cannot change a user's password or consent.
     * Sends: PUT /api/v1/users/me/password and PUT /api/v1/users/me/marketing-consent with a SERVICE token.
     * Expects: 403 for both (refused by security before any controller).
     */
    @Test
    void serviceToken_onAccountSettings_returns403() throws Exception {
        mockMvc.perform(put("/api/v1/users/me/password").header("Authorization", "Bearer " + signToken("SERVICE"))
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/users/me/marketing-consent").header("Authorization", "Bearer " + signToken("SERVICE"))
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }
}
