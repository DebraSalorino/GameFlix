package com.gameflix.auth.dto;

import java.time.Instant;

/**
 * The JSON body of a successful login or refresh (200), for example
 * {@code {"accessToken":"<jwt>","tokenType":"Bearer","expiresIn":900,"refreshToken":"<43 chars>",
 * "refreshExpiresAt":"2026-12-14T12:00:00Z"}}.
 *
 * <p>Where it sits: {@code TokenService} builds it; {@code AuthController.login} and
 * {@code RefreshController.refresh} return it.
 *
 * <p>Satisfies SPEC.md section 2 (login success body) and section 4 ("expiresIn in the login
 * response = ttlSeconds"); release 2 adds the refresh token (docs/SPEC-R2.md section 4.3: "the
 * existing body plus refreshToken, refreshExpiresAt"). Every release 1 field is unchanged.
 *
 * @param accessToken      the signed JWT (JSON Web Token: a signed string that proves who the caller is)
 * @param tokenType        always "Bearer": the client sends {@code Authorization: Bearer <token>}
 * @param expiresIn        how many seconds the access token stays valid
 * @param refreshToken     the opaque refresh token (shown once; only its hash is stored), or null
 * @param refreshExpiresAt when the refresh token stops working, or null
 */
public record TokenResponse(String accessToken, String tokenType, long expiresIn,
                            String refreshToken, Instant refreshExpiresAt) {

    /**
     * An access token without a refresh token (the release 1 shape).
     *
     * @param accessToken the signed JWT
     * @param tokenType   "Bearer"
     * @param expiresIn   seconds the access token stays valid
     */
    public TokenResponse(String accessToken, String tokenType, long expiresIn) {
        this(accessToken, tokenType, expiresIn, null, null);
    }
}
