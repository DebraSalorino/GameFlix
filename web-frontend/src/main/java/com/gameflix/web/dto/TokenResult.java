package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * A successful login, as Auth's {@code POST /api/auth/login} returns it.
 *
 * <p>Where it sits: {@code AuthClient.login} → {@code TokenCookie.write} (the token goes straight
 * into the HttpOnly cookie and is never shown on a page).
 *
 * <p>Satisfies docs/SPEC.md section 8 (sign-in state; M-01).
 *
 * @param accessToken the signed JWT
 * @param tokenType   "Bearer"
 * @param expiresIn   seconds the token stays valid (900)
 * @param refreshToken     the refresh token (docs/SPEC-R2.md section 4.3)
 * @param refreshExpiresAt when the refresh token stops working
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TokenResult(String accessToken, String tokenType, long expiresIn,
                          String refreshToken, Instant refreshExpiresAt) {
}
