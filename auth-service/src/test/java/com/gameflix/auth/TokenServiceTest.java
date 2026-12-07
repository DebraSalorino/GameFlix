package com.gameflix.auth;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Field;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Proves the key id and the service token of {@link TokenService} (run 04-key-ids-and-service-token,
 * spec.md AC-1 and AC-6; docs/SPEC-R2.md sections 3.3 and 3.5).
 *
 * <p>Where it sits: a plain unit test, no Spring. It builds a real HS256 encoder and a matching
 * decoder from one random key, asks {@link TokenService} for a token, then decodes that token and
 * reads its header and claims, exactly as Catalog and Subscription would.
 */
class TokenServiceTest {

    private TokenService tokenService;
    private NimbusJwtDecoder decoder;

    /**
     * Builds a fresh random 32-byte key, the encoder that signs with it, the decoder that checks
     * it, and a {@link TokenService} with a 900-second lifetime and key id "k1".
     */
    @BeforeEach
    void setUp() {
        // A new random key for every test, so no secret is written in the code.
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        SecretKey key = new SecretKeySpec(keyBytes, "HmacSHA256");

        // The same encoder and decoder types SecurityConfig and the other services use.
        // The key carries the same id as the header: Nimbus picks the signing key by "kid"
        // (fixture corrected in run 04, see work/done/04-key-ids-and-service-token/assumptions.md).
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(key).keyID("k1").build())));
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();

        tokenService = new TokenService(encoder, 900, "k1");
    }

    /**
     * Rule AC-1: a login token carries header kid = the configured key id, and keeps all its claims.
     * Sends: createToken for user id 7, role USER, region EU.
     * Expects: header kid "k1"; iss gameflix-auth, sub "7", role USER, region EU, exp = iat + 900 s.
     */
    @Test
    void createToken_writesKidHeaderAndKeepsClaims() throws Exception {
        User user = new User("debra_s", "debra@example.test", "hash", "EU", Role.USER);
        // An unsaved User has no id; set the private field so the token has a real "sub".
        Field idField = User.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(user, 7L);

        String token = tokenService.createToken(user).accessToken();
        Jwt jwt = decoder.decode(token);

        assertEquals("k1", jwt.getHeaders().get("kid"));
        assertEquals("gameflix-auth", jwt.getClaimAsString("iss"));
        assertEquals("7", jwt.getSubject());
        assertEquals("USER", jwt.getClaimAsString("role"));
        assertEquals("EU", jwt.getClaimAsString("region"));
        Instant issuedAt = jwt.getIssuedAt();
        Instant expiresAt = jwt.getExpiresAt();
        assertEquals(Duration.ofSeconds(900), Duration.between(issuedAt, expiresAt));
    }

    /**
     * Rule AC-6: a service token has role SERVICE, sub = the user id, a 60-second life and the kid.
     * Sends: issueServiceToken(5).
     * Expects: role "SERVICE", sub "5", exp = iat + 60 s, header kid "k1", iss gameflix-auth.
     */
    @Test
    void issueServiceToken_hasServiceRoleAndSixtySecondLife() {
        String token = tokenService.issueServiceToken(5L);
        Jwt jwt = decoder.decode(token);

        assertEquals("SERVICE", jwt.getClaimAsString("role"));
        assertEquals("5", jwt.getSubject());
        assertEquals("k1", jwt.getHeaders().get("kid"));
        assertEquals("gameflix-auth", jwt.getClaimAsString("iss"));
        Instant issuedAt = jwt.getIssuedAt();
        Instant expiresAt = jwt.getExpiresAt();
        assertEquals(Duration.ofSeconds(60), Duration.between(issuedAt, expiresAt));
    }
}
