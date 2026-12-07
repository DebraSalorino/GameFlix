package com.gameflix.subscription;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves {@link KeyIdJwtDecoder}: it picks the current or the previous signing key from the
 * token header's {@code kid}, and refuses anything else (run 04-key-ids-and-service-token,
 * spec.md AC-2, AC-3, AC-4; docs/SPEC-R2.md section 3.3).
 *
 * <p>Where it sits: a plain unit test, no Spring. In the running service Spring Security calls
 * this decoder for every request that carries a Bearer token; a thrown {@code JwtException}
 * becomes a 401.
 */
class KeyIdJwtDecoderTest {

    private SecretKey currentKey;
    private SecretKey previousKey;

    /**
     * Builds two different random 32-byte HS256 keys: the current one ("k1") and the previous
     * one ("k0").
     */
    @BeforeEach
    void setUp() {
        currentKey = randomKey();
        previousKey = randomKey();
    }

    /**
     * Rule AC-2: a token signed with the current key and kid = current id is accepted.
     * Sends: a valid token with header kid "k1", signed with the current key.
     * Expects: decode returns the token with sub "42".
     */
    @Test
    void currentKid_isAccepted() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);
        String token = sign(currentKey, "k1", "gameflix-auth", Instant.now().plusSeconds(900));

        Jwt jwt = decoder.decode(token);

        assertEquals("42", jwt.getSubject());
    }

    /**
     * Rule AC-2: a token with no kid at all (as issued before this run) is checked with the current key.
     * Sends: a valid token with no kid header, signed with the current key.
     * Expects: decode returns the token with sub "42".
     */
    @Test
    void noKid_isCheckedWithCurrentKey() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);
        String token = sign(currentKey, null, "gameflix-auth", Instant.now().plusSeconds(900));

        Jwt jwt = decoder.decode(token);

        assertEquals("42", jwt.getSubject());
    }

    /**
     * Rule AC-3: with previous id k0 configured, a token signed with the k0 key and kid k0 is accepted.
     * Sends: a valid token with header kid "k0", signed with the previous key.
     * Expects: decode returns the token with sub "42".
     */
    @Test
    void previousKid_isAcceptedWhenConfigured() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", previousKey, "k0");
        String token = sign(previousKey, "k0", "gameflix-auth", Instant.now().plusSeconds(900));

        Jwt jwt = decoder.decode(token);

        assertEquals("42", jwt.getSubject());
    }

    /**
     * Rule AC-4: an unknown kid is refused.
     * Sends: a token with header kid "zzz", signed with the current key.
     * Expects: BadJwtException (Spring Security answers 401).
     */
    @Test
    void unknownKid_isRefused() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", previousKey, "k0");
        String token = sign(currentKey, "zzz", "gameflix-auth", Instant.now().plusSeconds(900));

        assertThrows(BadJwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule AC-4: a k0 token is refused when no previous key is configured.
     * Sends: a token with header kid "k0", signed with the previous key, to a decoder built with nulls.
     * Expects: BadJwtException.
     */
    @Test
    void previousKid_isRefusedWhenNotConfigured() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);
        // Signed with the CURRENT key, so only the kid rule can refuse it (run 04 review).
        String token = sign(currentKey, "k0", "gameflix-auth", Instant.now().plusSeconds(900));

        assertThrows(BadJwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule AC-4: the kid only picks the key; the signature is still checked.
     * Sends: a token with header kid "k1" but signed with the previous (wrong) key.
     * Expects: a JwtException (bad signature).
     */
    @Test
    void currentKidWithWrongKey_isRefused() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", previousKey, "k0");
        String token = sign(previousKey, "k1", "gameflix-auth", Instant.now().plusSeconds(900));

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule AC-4: an expired token is still refused.
     * Sends: a token with kid "k1", signed with the current key, issued 1000 s ago, expired 100 s ago.
     * Expects: a JwtException.
     */
    @Test
    void expiredToken_isRefused() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);
        Instant issuedAt = Instant.now().minusSeconds(1000);
        Instant expiresAt = Instant.now().minusSeconds(100);
        String token = sign(currentKey, "k1", "gameflix-auth", issuedAt, expiresAt);

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule AC-4: a token from another issuer is still refused.
     * Sends: a token with kid "k1", signed with the current key, but iss "evil".
     * Expects: a JwtException.
     */
    @Test
    void wrongIssuer_isRefused() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);
        String token = sign(currentKey, "k1", "evil", Instant.now().plusSeconds(900));

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule (contract): an unreadable token is refused as a bad token.
     * Sends: the string "not-a-jwt".
     * Expects: BadJwtException.
     */
    @Test
    void garbage_isRefused() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", null, null);

        assertThrows(BadJwtException.class, () -> decoder.decode("not-a-jwt"));
    }

    /**
     * Makes a random 32-byte HS256 key, like {@code openssl rand -base64 32}.
     *
     * @return the key
     */
    private static SecretKey randomKey() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    /**
     * Signs a token issued now, shaped like the Auth Service's.
     *
     * @param key       the key to sign with
     * @param kid       the header kid, or null for no kid
     * @param issuer    the iss claim
     * @param expiresAt the exp claim
     * @return the compact JWT string
     */
    private static String sign(SecretKey key, String kid, String issuer, Instant expiresAt) {
        return sign(key, kid, issuer, Instant.now(), expiresAt);
    }

    /**
     * Signs a token shaped like the Auth Service's: sub "42", role USER, region US.
     *
     * @param key       the key to sign with
     * @param kid       the header kid, or null for no kid
     * @param issuer    the iss claim
     * @param issuedAt  the iat claim
     * @param expiresAt the exp claim
     * @return the compact JWT string
     */
    private static String sign(SecretKey key, String kid, String issuer, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("42")
                .claim("role", "USER")
                .claim("region", "US")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();

        // Only write a kid when the test asks for one.
        JwsHeader header;
        if (kid == null) {
            header = JwsHeader.with(MacAlgorithm.HS256).build();
        } else {
            header = JwsHeader.with(MacAlgorithm.HS256).keyId(kid).build();
        }

        // The key carries the same id as the header: Nimbus picks the signing key by "kid"
        // (fixture corrected in run 04, see work/done/04-key-ids-and-service-token/assumptions.md).
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
                new OctetSequenceKey.Builder(key).keyID(kid).build())));
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /**
     * Rule AC-4 on the previous-key path (run 04 review): an expired token is refused even when
     * its kid selects the previous key.
     * Sends: a k0 token signed with the previous key, issued 1000 s ago and expired 100 s ago.
     * Expects: a JwtException.
     */
    @Test
    void expiredToken_isRefusedOnPreviousKeyToo() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", previousKey, "k0");
        String token = sign(previousKey, "k0", "gameflix-auth",
                Instant.now().minusSeconds(1000), Instant.now().minusSeconds(100));

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    /**
     * Rule AC-4 on the previous-key path: a wrong issuer is refused there too.
     * Sends: a k0 token signed with the previous key but with iss "evil".
     * Expects: a JwtException.
     */
    @Test
    void wrongIssuer_isRefusedOnPreviousKeyToo() {
        KeyIdJwtDecoder decoder = new KeyIdJwtDecoder(currentKey, "k1", previousKey, "k0");
        String token = sign(previousKey, "k0", "evil", Instant.now().plusSeconds(900));

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }
}
