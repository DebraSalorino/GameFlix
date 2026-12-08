package com.gameflix.catalog;

import com.gameflix.catalog.dto.CatalogExportResponse;
import com.gameflix.catalog.dto.ExportFavorite;
import com.gameflix.catalog.dto.ExportPlay;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Proves who may call {@code GET /api/v1/me/export} on Catalog and what it answers (run
 * 23-data-export, spec.md AC-1; docs/SPEC-R2.md section 6.x; REQ-DAT-001).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link CatalogExportController} and the real security rules from {@link SecurityConfig};
 * {@link CatalogExportService} is a mock, so no database is needed. Tokens are signed with the
 * service's own key and header kid "k1", as in the other security tests.
 */
// @WebMvcTest: start only the web layer for CatalogExportController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(CatalogExportController.class)
@Import(SecurityConfig.class)
class CatalogExportControllerSecurityTest {

    // The account id ("sub") in the signed tokens.
    private static final Long USER_ID = 42L;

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

    // @MockitoBean: a Mockito mock of CatalogExportService in the context; the real one needs the database.
    @MockitoBean
    private CatalogExportService catalogExportService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    CatalogExportControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule AC-1 (spec.md contract): a signed-in USER gets 200 with the keys favorites and
     * playHistory, and the service receives the caller from the token (no profile selected).
     * Sends: GET /api/v1/me/export with a USER token for account 42 without a profileId claim.
     * Expects: 200; $.favorites[0].gameId 3; $.playHistory[0].playCount 2;
     * exportFor(CurrentUser(42, USER, US, null)).
     */
    @Test
    void export_withUserToken_returns200() throws Exception {
        Instant when = Instant.parse("2026-11-01T10:00:00Z");
        CatalogExportResponse answer = new CatalogExportResponse(
                List.of(new ExportFavorite(40L, 3L, when)),
                List.of(new ExportPlay(40L, 3L, when, when, 2)));
        when(catalogExportService.exportFor(any(CurrentUser.class))).thenReturn(answer);

        mockMvc.perform(get("/api/v1/me/export").header("Authorization", bearer("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites").isArray())
                .andExpect(jsonPath("$.favorites[0].gameId").value(3))
                .andExpect(jsonPath("$.playHistory").isArray())
                .andExpect(jsonPath("$.playHistory[0].playCount").value(2));

        verify(catalogExportService).exportFor(new CurrentUser(USER_ID, "USER", "US", null));
    }

    /**
     * Rule AC-1 (spec.md contract: USER or ADMIN): an administrator may export their own data.
     * Sends: GET /api/v1/me/export with an ADMIN token.
     * Expects: 200.
     */
    @Test
    void export_withAdminToken_returns200() throws Exception {
        when(catalogExportService.exportFor(any(CurrentUser.class)))
                .thenReturn(new CatalogExportResponse(List.of(), List.of()));

        mockMvc.perform(get("/api/v1/me/export").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorites").isArray());
    }

    /**
     * Rule AC-1 (spec.md contract: none → 401): the export needs a token.
     * Sends: GET /api/v1/me/export with no Authorization header.
     * Expects: 401; the service is never called.
     */
    @Test
    void export_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/me/export"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(catalogExportService);
    }

    /**
     * @param role "USER", "ADMIN" or "SERVICE"
     * @return the Authorization header value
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
