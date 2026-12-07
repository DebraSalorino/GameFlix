package com.gameflix.subscription;

import com.nimbusds.jose.JWSObject;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import javax.crypto.SecretKey;
import java.text.ParseException;

/**
 * Checks a token with the right one of two keys, chosen by the token's {@code kid} header, so the
 * shared signing secret can be rotated without signing everybody out at once.
 *
 * <p>Where it sits: Spring Security's resource server calls {@link #decode} for every request
 * that carries a Bearer token (it is the {@code jwtDecoder} bean of {@link SecurityConfig}).
 * After this returns, the security converter turns the token into a {@link CurrentUser}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.3 (JWT security memo, recommendation 3): accept the
 * current key, or the previous key while one is configured; no {@code kid} means the current key;
 * an unknown {@code kid} is 401. Signature, {@code exp} and {@code iss} are still validated.
 * Rotation steps: docs/RUNBOOK.md.
 */
public class KeyIdJwtDecoder implements JwtDecoder {

    // Every GameFlix token is issued by the Auth Service with this "iss".
    private static final String TOKEN_ISSUER = "gameflix-auth";

    private final NimbusJwtDecoder currentDecoder;
    private final String currentKeyId;
    private final NimbusJwtDecoder previousDecoder;
    private final String previousKeyId;

    /**
     * @param currentKey    the key Auth signs with now (JWT_SECRET)
     * @param currentKeyId  its id, for example "k1" (JWT_KEY_ID)
     * @param previousKey   the key before the last rotation (JWT_PREVIOUS_SECRET), or null
     * @param previousKeyId its id (JWT_PREVIOUS_KEY_ID), or null
     */
    public KeyIdJwtDecoder(SecretKey currentKey, String currentKeyId, SecretKey previousKey, String previousKeyId) {
        this.currentDecoder = buildDecoder(currentKey);
        this.currentKeyId = currentKeyId;
        // A previous key counts only when both the key and its id are given.
        if (previousKey != null && previousKeyId != null && !previousKeyId.isBlank()) {
            this.previousDecoder = buildDecoder(previousKey);
            this.previousKeyId = previousKeyId;
        } else {
            this.previousDecoder = null;
            this.previousKeyId = null;
        }
    }

    /**
     * Reads the token's {@code kid} and lets the matching decoder check it.
     *
     * @param token the compact JWT from the Authorization header
     * @return the verified token
     * @throws JwtException if the key id is unknown, the token cannot be read, or the signature,
     *                      {@code exp} or {@code iss} check fails (Spring Security answers 401)
     */
    @Override
    public Jwt decode(String token) throws JwtException {
        // Read only the header (not trusted yet: the signature is checked below).
        String keyId;
        try {
            keyId = JWSObject.parse(token).getHeader().getKeyID();
        } catch (ParseException notAToken) {
            throw new BadJwtException("The token cannot be read");
        }

        // No kid, or the current id: the current key.
        if (keyId == null || keyId.equals(currentKeyId)) {
            return currentDecoder.decode(token);
        }

        // The previous id, while a previous key is configured: the previous key.
        if (previousDecoder != null && keyId.equals(previousKeyId)) {
            return previousDecoder.decode(token);
        }

        // SECURITY: any other kid names a key this service does not have; refuse it.
        throw new BadJwtException("Unknown signing key id");
    }

    /**
     * Builds one key's checker: HS256 only, then {@code exp}, {@code nbf} and {@code iss}.
     *
     * @param key an HMAC-SHA256 key
     * @return the decoder for that key
     */
    private static NimbusJwtDecoder buildDecoder(SecretKey key) {
        // SECURITY: accept only HS256 signatures made with this key.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        // SECURITY: also check exp, nbf and iss = gameflix-auth.
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(TOKEN_ISSUER));
        return decoder;
    }
}
