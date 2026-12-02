package com.gameflix.subscription;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Who is calling: the three facts this service needs from the verified token.
 *
 * <p>Where it sits: after Spring Security has verified the token, the converter in
 * {@link SecurityConfig} calls {@link #from(Jwt)} once and stores the result as the request's
 * principal. Controllers receive it with {@code @AuthenticationPrincipal CurrentUser} and pass it
 * to the services. No other code reads token claims.
 *
 * <p>Satisfies docs/SPEC.md section 11, rule E-1 (claims read in exactly one place; adding
 * profiles later is one field and one line here) and section 4 (token claims).
 *
 * @param userId the user's id, from {@code sub}
 * @param role   "USER" or "ADMIN", from {@code role}
 * @param region "US", "EU" or "UK", from {@code region} (null if a token ever lacks it)
 */
public record CurrentUser(Long userId, String role, String region) {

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
        return new CurrentUser(userId, role, region);
    }
}
