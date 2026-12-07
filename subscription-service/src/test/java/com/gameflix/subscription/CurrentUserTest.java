package com.gameflix.subscription;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Proves {@link CurrentUser#from(Jwt)} reads the optional {@code profileId} claim
 * (run 04-key-ids-and-service-token, spec.md AC-7; docs/SPEC-R2.md section 3.4).
 *
 * <p>Where it sits: a plain unit test, no Spring. In the running service the security converter
 * calls {@code from} once per request, after the token is verified.
 */
class CurrentUserTest {

    /**
     * Rule AC-7: a token without a profileId claim gives a null profileId; the other fields stay.
     * Sends: a Jwt with sub "42", role USER, region US and no profileId.
     * Expects: userId 42, role USER, region US, profileId null.
     */
    @Test
    void from_withoutProfileId_givesNullProfileId() {
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .subject("42")
                .claim("role", "USER")
                .claim("region", "US")
                .build();

        CurrentUser currentUser = CurrentUser.from(jwt);

        assertEquals(42L, currentUser.userId());
        assertEquals("USER", currentUser.role());
        assertEquals("US", currentUser.region());
        assertNull(currentUser.profileId());
    }

    /**
     * Rule AC-7: a token with profileId 5 gives profileId 5; the other fields stay.
     * Sends: a Jwt with sub "42", role USER, region US and profileId 5.
     * Expects: userId 42, role USER, region US, profileId 5.
     */
    @Test
    void from_withProfileId_readsIt() {
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .subject("42")
                .claim("role", "USER")
                .claim("region", "US")
                .claim("profileId", 5)
                .build();

        CurrentUser currentUser = CurrentUser.from(jwt);

        assertEquals(42L, currentUser.userId());
        assertEquals("USER", currentUser.role());
        assertEquals("US", currentUser.region());
        assertEquals(5L, currentUser.profileId());
    }
}
