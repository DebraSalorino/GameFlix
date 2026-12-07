package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The signed-in user's account, as Auth's {@code GET /api/users/me} returns it.
 *
 * <p>Where it sits: {@code AuthClient.me} → {@code account.html}. The frontend reads role and
 * region from here, never by decoding the token itself.
 *
 * <p>Satisfies docs/SPEC.md section 8 ("reads role and region for display by calling
 * GET /api/users/me"; account page).
 *
 * @param id       the user's id
 * @param username the username
 * @param email    the email (null for legacy accounts)
 * @param role     USER or ADMIN
 * @param region   US, EU or UK
 * @param marketingConsent whether the user currently agrees to marketing (docs/SPEC-R2.md 4.5)
 * @param selectedProfileId the profile in the token, or null when none is selected (run 10)
 * @param profileCount      how many profiles the account has (run 10)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserProfile(Long id, String username, String email, String role, String region,
                          boolean marketingConsent, Long selectedProfileId, long profileCount) {
}
