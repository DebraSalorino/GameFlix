package com.gameflix.auth;

import com.gameflix.auth.dto.TokenResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Creates the signed login token (JWT: JSON Web Token, a signed string that proves who the caller is).
 *
 * <p>Where it sits: controller → {@link AuthService} → <b>TokenService</b>. It is called only after
 * the password has been checked. Checking tokens on later requests is done by Spring Security with
 * the {@code JwtDecoder} bean in {@link SecurityConfig}, not here.
 *
 * <p>Satisfies SPEC.md section 4 ("JWT": HS256, claims iss/sub/role/iat/exp only, 900-second
 * lifetime) and the assignment requirement "signed JWT with exp". The final build adds the
 * {@code region} claim (docs/SPEC.md sections 4 and 5, M-01).
 */
// @Service: tells Spring to create one shared instance of this class and inject it where needed.
@Service
public class TokenService {

    // A service token lives 60 seconds: long enough for one call between services (SPEC-R2 3.5).
    private static final long SERVICE_TOKEN_SECONDS = 60;

    private final JwtEncoder jwtEncoder;
    private final long ttlSeconds;
    private final String keyId;
    private final RefreshTokenService refreshTokenService;

    /**
     * @param jwtEncoder the HS256 encoder built in {@link SecurityConfig}
     * @param ttlSeconds token lifetime in seconds, from {@code gameflix.jwt.ttl-seconds} (900)
     * @param keyId      the signing key's id, written as {@code kid} in every token header, from
     *                   {@code gameflix.jwt.key-id} (JWT_KEY_ID, default k1; SPEC-R2 3.3)
     * @param refreshTokenService issues the refresh token that goes with each access token
     */
    // @Value: copies the value of a property from application.properties into this parameter.
    public TokenService(JwtEncoder jwtEncoder,
                        @Value("${gameflix.jwt.ttl-seconds}") long ttlSeconds,
                        @Value("${gameflix.jwt.key-id}") String keyId,
                        RefreshTokenService refreshTokenService) {
        this.jwtEncoder = jwtEncoder;
        this.ttlSeconds = ttlSeconds;
        this.keyId = keyId;
        this.refreshTokenService = refreshTokenService;
    }

    /**
     * Builds and signs a token for a user who has just logged in, with a refresh token in a new
     * sign-in family (docs/SPEC-R2.md section 4.3).
     *
     * @param user the authenticated user
     * @return the access token, "Bearer", its lifetime in seconds, the refresh token and its expiry
     */
    public TokenResponse createToken(User user) {
        return createToken(user, null, null);
    }

    /**
     * Builds and signs an access token and issues a refresh token in the given family; used at
     * sign-in (no family yet) and on every refresh (the same family, the same selected profile).
     *
     * @param user              the user
     * @param familyId          the sign-in family to continue, or null for a new sign-in
     * @param selectedProfileId the profile chosen for this sign-in, or null (used from run 09)
     * @return the access token, "Bearer", its lifetime, the refresh token and its expiry
     */
    public TokenResponse createToken(User user, String familyId, Long selectedProfileId) {
        String tokenValue = createAccessToken(user, selectedProfileId);

        // The refresh token that lets the client get a new access token later (only its hash is kept).
        RefreshTokenService.IssuedRefreshToken refresh =
                refreshTokenService.issue(user.getId(), familyId, selectedProfileId);
        return new TokenResponse(tokenValue, "Bearer", ttlSeconds, refresh.token(), refresh.expiresAt());
    }

    /**
     * Builds and signs only an access token; used directly when a profile is selected
     * (docs/SPEC-R2.md section 4.4), where the sign-in keeps its refresh token.
     *
     * @param user      the user
     * @param profileId the selected profile, or null for none
     * @return the signed access token
     */
    public String createAccessToken(User user, Long profileId) {
        // Use one "now" for both times, so exp is exactly iat + ttlSeconds.
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(ttlSeconds);

        // SECURITY: only these claims (docs/SPEC.md section 4, plus profileId from SPEC-R2 3.4). The payload is Base64URL-encoded,
        // not encrypted, so anyone holding the token can read it: no email, username or password
        // goes in here. "region" lets Catalog and Subscription apply regional rules on their own.
        // builder() starts an empty claim set, each line below adds one claim, and build()
        // finishes it. (Spring Security's API requires this "builder" style for claims.)
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(user.getId()))
                .claim("role", user.getRole().name())
                .claim("region", user.getRegion())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt);
        // "profileId" (a number) only when a profile is selected (docs/SPEC-R2.md section 3.4).
        if (profileId != null) {
            builder.claim("profileId", profileId);
        }
        return sign(builder.build());
    }

    /** @return the access token's lifetime in seconds (900) */
    public long getTtlSeconds() {
        return ttlSeconds;
    }

    /**
     * Signs a short-lived token for a call between services when no user is signed in, for
     * example the job that anonymizes deleted accounts (docs/SPEC-R2.md section 3.5, D-71).
     * Catalog and Subscription accept role SERVICE only on {@code /api/v1/internal/**}.
     *
     * @param userId the user the call is about (becomes {@code sub})
     * @return the signed token, valid for 60 seconds
     */
    public String issueServiceToken(Long userId) {
        Instant issuedAt = Instant.now();

        // SECURITY: anyone holding the shared secret can mint this token; that is the trust model
        // ADR-001 already accepts. The short lifetime limits what a leaked token can do.
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("gameflix-auth")
                .subject(String.valueOf(userId))
                .claim("role", "SERVICE")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(SERVICE_TOKEN_SECONDS))
                .build();
        return sign(claims);
    }

    /**
     * Signs claims with the HS256 key and names the key in the header.
     *
     * @param claims the finished claim set
     * @return the compact "header.payload.signature" token
     */
    private String sign(JwtClaimsSet claims) {
        // Name HS256 explicitly (without it Nimbus would assume RS256, a public/private key
        // algorithm, and fail). keyId adds "kid": the verifying services use it to pick the key,
        // so the secret can be rotated (docs/SPEC-R2.md section 3.3, docs/RUNBOOK.md).
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).keyId(keyId).build();

        // Sign the header + claims with the secret key and get the compact "xxx.yyy.zzz" string.
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
