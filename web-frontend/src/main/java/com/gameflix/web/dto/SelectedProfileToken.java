package com.gameflix.web.dto;

/**
 * The Auth Service's answer to selecting a profile: a new access token carrying {@code profileId}
 * (docs/SPEC-R2.md section 4.4).
 *
 * @param token     the access token
 * @param expiresIn its lifetime in seconds
 */
public record SelectedProfileToken(String token, long expiresIn) {
}
