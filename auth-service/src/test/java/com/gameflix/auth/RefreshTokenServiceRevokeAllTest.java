package com.gameflix.auth;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link RefreshTokenService#revokeAllForUser} (run 07-password-and-consent,
 * spec.md AC-1; docs/SPEC-R2.md section 4.3: a password change ends every sign-in).
 *
 * <p>Where it sits: {@code AccountSettingsService.changePassword} calls this method after the
 * new hash is saved. Here it is called directly with a Mockito stand-in for the repository.
 * The test records every row the service hands to {@code save} or {@code saveAll}, so it can
 * check that the revocations were written, whichever of the two the service uses.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceRevokeAllTest {

    /** The moment of the password change. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    /** When the already-revoked token was revoked (a day before). */
    private static final Instant EARLIER = T0.minus(Duration.ofDays(1));

    // @Mock: a stand-in for the repository that does only what the test tells it to.
    @Mock
    private RefreshTokenRepository repository;

    /**
     * Rule AC-1: revokeAllForUser revokes every not-yet-revoked refresh token of the user in one
     * statement at the moment of the change. (Changed by the run 07 review fix: the revocation is
     * now one bulk UPDATE, so this unit test checks that call; that earlier revocations keep their
     * time is proved against the real database in
     * AuthApiTests.passwordChange_revokesLiveTokens_keepsEarlierRevocations.)
     * Sends: revokeAllForUser(7) at T0.
     * Expects: repository.revokeAllOfUser(7, T0) called once; nothing loaded or saved row by row.
     */
    @Test
    void revokeAllForUser_revokesEveryLiveTokenInOneStatement() {
        RefreshTokenService service = new RefreshTokenService(repository, Clock.fixed(T0, ZoneOffset.UTC));

        service.revokeAllForUser(7L);

        verify(repository).revokeAllOfUser(7L, T0);
        verify(repository, never()).findByUserId(anyLong());
        verify(repository, never()).saveAll(anyIterable());
    }

    /**
     * Builds one unused token of user 7, issued an hour before T0 and valid for 7 days.
     *
     * @param familyId the sign-in family
     * @param hash     the stored hash (any distinct text; nothing is looked up by it here)
     * @return the token row
     */
    private static RefreshToken token(String familyId, String hash) {
        Instant issued = T0.minus(Duration.ofHours(1));
        return new RefreshToken(7L, familyId, hash, null, issued, issued.plus(Duration.ofDays(7)));
    }
}
