package com.gameflix.auth.dto;

/**
 * Body of selecting a profile: the refresh token of the sign-in that should remember it
 * (docs/SPEC-R2.md section 4.4).
 *
 * @param refreshToken the current refresh token
 */
public record SelectProfileRequest(String refreshToken) {
}
