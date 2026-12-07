package com.gameflix.catalog;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Who is calling: the facts this service needs from the verified token.
 *
 * <p>Where it sits: after Spring Security has verified the token, the converter in
 * {@link SecurityConfig} calls {@link #from(Jwt)} once and stores the result as the request's
 * principal. Controllers receive it with {@code @AuthenticationPrincipal CurrentUser} and pass it
 * to the services. No other code reads token claims.
 *
 * <p>New in Catalog in release 2 (reverses D-39); no Catalog endpoint reads it yet.
 *
 * <p>Satisfies docs/SPEC.md section 11, rule E-1 (claims read in exactly one place; adding
 * profiles later is one field and one line here) and section 4 (token claims).
 *
 * @param userId    the user's id, from {@code sub}
 * @param role      "USER", "ADMIN" or "SERVICE", from {@code role}
 * @param region    "US", "EU" or "UK", from {@code region} (null if a token lacks it, e.g. SERVICE)
 * @param profileId the selected profile, from {@code profileId}; null when no profile is selected
 *                  (docs/SPEC-R2.md section 3.4; no endpoint uses it before the profiles runs)
 */
public record CurrentUser(Long userId, String role, String region, Long profileId) {

    /**
     * A caller with no profile selected (the shape every token had in release 1).
     *
     * @param userId the user's id
     * @param role   "USER", "ADMIN" or "SERVICE"
     * @param region "US", "EU" or "UK"
     */
    public CurrentUser(Long userId, String role, String region) {
        this(userId, role, region, null);
    }

    /**
     * Reads the claims of a token whose signature, issuer and expiry are already verified.
     *
     * @param jwt the verified token
     * @return the caller
     */
    public static CurrentUser from(Jwt jwt) {
        // "sub" holds the user id as text (the Auth Service's TokenService puts it there).
        Long userId = Long.parseLong(jwt.getSubject());
        String role = jwt.getClaimAsString("role");
        String region = jwt.getClaimAsString("region");

        // "profileId" is a number, present only when a profile is selected (SPEC-R2 3.4).
        Long profileId = null;
        String profileIdText = jwt.getClaimAsString("profileId");
        if (profileIdText != null) {
            profileId = Long.parseLong(profileIdText);
        }
        return new CurrentUser(userId, role, region, profileId);
    }
}
