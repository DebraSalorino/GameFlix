package com.gameflix.subscription;

import com.gameflix.subscription.dto.ExportSession;
import com.gameflix.subscription.dto.ExportSubscription;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.SubscriptionExportResponse;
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
import java.math.BigDecimal;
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
 * Proves who may call {@code GET /api/v1/me/export} on Subscription and what it answers (run
 * 23-data-export, spec.md AC-1; docs/SPEC-R2.md section 7.9; REQ-DAT-001).
 *
 * <p>Where it sits: a "web slice" test. {@code @WebMvcTest} starts only the web layer for
 * {@link SubscriptionExportController} and the real security rules from {@link SecurityConfig};
 * {@link SubscriptionExportService} is a mock, so no database is needed. Tokens are signed with
 * the service's own key and header kid "k1", as in the other security tests.
 */
// @WebMvcTest: start only the web layer for SubscriptionExportController.
// @Import(SecurityConfig.class): also load our security rules, which the web slice does not scan.
@WebMvcTest(SubscriptionExportController.class)
@Import(SecurityConfig.class)
class SubscriptionExportControllerSecurityTest {

    // The account id ("sub") in the signed tokens.
    private static final Long TOKEN_SUBJECT = 12L;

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

    // @MockitoBean: a Mockito mock of SubscriptionExportService in the context; the real one needs the database.
    @MockitoBean
    private SubscriptionExportService subscriptionExportService;

    private final MockMvc mockMvc;
    private final SecretKey jwtSecretKey;

    /**
     * @param mockMvc      sends fake HTTP requests through the security filters
     * @param jwtSecretKey the service's own key, built by SecurityConfig from the random secret
     */
    // @Autowired: in a test class, tells Spring to fill these constructor parameters.
    @Autowired
    SubscriptionExportControllerSecurityTest(MockMvc mockMvc, SecretKey jwtSecretKey) {
        this.mockMvc = mockMvc;
        this.jwtSecretKey = jwtSecretKey;
    }

    /**
     * Rule AC-1 (spec.md contract): a signed-in USER gets 200 with the keys subscriptions,
     * invoices and sessions, and the service receives the caller from the token.
     * Sends: GET /api/v1/me/export with a USER token for account 12.
     * Expects: 200; $.subscriptions[0].planName "Premium"; $.invoices[0].outcome "PAID";
     * $.sessions[0].gameTitle "Frost Harbor"; exportFor(CurrentUser(12, USER, US, null)).
     */
    @Test
    void export_withUserToken_returns200() throws Exception {
        Instant when = Instant.parse("2026-11-01T10:00:00Z");
        SubscriptionExportResponse answer = new SubscriptionExportResponse(
                List.of(new ExportSubscription(31L, "Premium", "ANNUAL", "CANCELED", "EUR", when, when, when)),
                List.of(new InvoiceResponse(77L, "INITIAL", new BigDecimal("9.99"), "EUR", "PAID", when)),
                List.of(new ExportSession(501L, 3L, "Frost Harbor", 40L, "web", when, when, null)));
        when(subscriptionExportService.exportFor(any(CurrentUser.class))).thenReturn(answer);

        mockMvc.perform(get("/api/v1/me/export").header("Authorization", bearer("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptions[0].planName").value("Premium"))
                .andExpect(jsonPath("$.invoices[0].outcome").value("PAID"))
                .andExpect(jsonPath("$.sessions[0].gameTitle").value("Frost Harbor"));

        verify(subscriptionExportService).exportFor(new CurrentUser(TOKEN_SUBJECT, "USER", "US", null));
    }

    /**
     * Rule AC-1 (spec.md contract: USER or ADMIN): an administrator may export their own data.
     * Sends: GET /api/v1/me/export with an ADMIN token.
     * Expects: 200 with the three (empty) lists.
     */
    @Test
    void export_withAdminToken_returns200() throws Exception {
        when(subscriptionExportService.exportFor(any(CurrentUser.class)))
                .thenReturn(new SubscriptionExportResponse(List.of(), List.of(), List.of()));

        mockMvc.perform(get("/api/v1/me/export").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptions").isArray())
                .andExpect(jsonPath("$.invoices").isArray())
                .andExpect(jsonPath("$.sessions").isArray());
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

        verifyNoInteractions(subscriptionExportService);
    }

    /**
     * @param role "USER" or "ADMIN"
     * @return the Authorization header value
     */
    private String bearer(String role) {
        return "Bearer " + signToken(role);
    }

    /**
     * Signs a token shaped like the Auth Service's (docs/SPEC.md section 4), with header kid "k1".
     *
     * @param role "USER" or "ADMIN"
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
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId("k1").build();
        // The key carries the same id as the header: Nimbus picks the signing key by "kid".
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(jwtSecretKey).keyID("k1").build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
