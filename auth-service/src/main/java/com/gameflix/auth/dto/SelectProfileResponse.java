package com.gameflix.auth.dto;

/**
 * Answer to selecting a profile: a new access token with {@code profileId}
 * (docs/SPEC-R2.md section 4.4).
 *
 * @param token     the access token
 * @param expiresIn its lifetime in seconds
 */
public record SelectProfileResponse(String token, long expiresIn) {
}
