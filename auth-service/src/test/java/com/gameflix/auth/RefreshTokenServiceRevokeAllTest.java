package com.gameflix.auth;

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
     * Rule AC-1: revokeAllForUser revokes every not-yet-revoked refresh token of the user and
     * saves it; a token that was already revoked keeps its original revocation time.
     * Sends: revokeAllForUser(7) at T0, where findByUserId(7) returns two live tokens (different
     * families) and one revoked a day earlier.
     * Expects: both live tokens have revokedAt T0 and were saved; the old one still has
     * revokedAt T0 - 1 day.
     */
    @Test
    void revokeAllForUser_revokesEveryLiveToken_keepsEarlierRevocations() {
        RefreshToken liveA = token("family-a", "hash-a");
        RefreshToken liveB = token("family-b", "hash-b");
        RefreshToken alreadyRevoked = token("family-c", "hash-c");
        alreadyRevoked.revoke(EARLIER);
        when(repository.findByUserId(7L)).thenReturn(List.of(liveA, liveB, alreadyRevoked));

        // Record what is saved, whether one row at a time or several at once.
        List<RefreshToken> saved = new ArrayList<>();
        lenient().when(repository.save(any(RefreshToken.class))).thenAnswer(invocation -> {
            RefreshToken row = invocation.getArgument(0);
            saved.add(row);
            return row;
        });
        lenient().when(repository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<RefreshToken> rows = invocation.getArgument(0);
            List<RefreshToken> result = new ArrayList<>();
            for (RefreshToken row : rows) {
                saved.add(row);
                result.add(row);
            }
            return result;
        });

        // Sanity: the live tokens start unrevoked.
        assertNull(liveA.getRevokedAt());
        assertNull(liveB.getRevokedAt());

        RefreshTokenService service = new RefreshTokenService(repository, Clock.fixed(T0, ZoneOffset.UTC));
        service.revokeAllForUser(7L);

        // SECURITY: every live token is now revoked at the moment of the change, and written.
        assertEquals(T0, liveA.getRevokedAt());
        assertEquals(T0, liveB.getRevokedAt());
        assertTrue(saved.contains(liveA), "live token A must be saved");
        assertTrue(saved.contains(liveB), "live token B must be saved");

        // The earlier revocation is evidence of what happened then; it is not overwritten.
        assertEquals(EARLIER, alreadyRevoked.getRevokedAt());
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
