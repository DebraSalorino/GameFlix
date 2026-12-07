package com.gameflix.auth;

import com.gameflix.auth.dto.TokenResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Edge cases of refresh found by the run 06 review (docs/SPEC-R2.md section 4.3; D-85):
 * two uses of one token at the same moment, and AuthService.refresh passing the family and the
 * selected profile on, or refusing when the account is gone.
 *
 * <p>Mockito only; no Spring, no database.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class RefreshEdgeCasesTest {

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TokenService tokenService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private AuditService auditService;

    // Run 09-profiles-api: AuthService now also creates the default profile at registration.
    @Mock
    private ProfileService profileService;

    /**
     * Rule (review finding 1): if a parallel request marked the same token used first, the save
     * is refused by optimistic locking and the whole family is revoked, as for any reuse.
     * Sends: consume("raw") where the token exists and is unused, but save() throws
     * ObjectOptimisticLockingFailureException.
     * Expects: RefreshRejectedException, and every token of the family revoked and saved.
     */
    @Test
    void sameTokenUsedAtTheSameMoment_isTreatedAsReuse() {
        RefreshTokenService service = new RefreshTokenService(refreshTokenRepository, Clock.fixed(NOW, ZoneOffset.UTC));
        RefreshToken token = new RefreshToken(7L, "family-1", RefreshTokenService.hash("raw"), null, NOW, NOW.plusSeconds(3600));
        RefreshToken sibling = new RefreshToken(7L, "family-1", RefreshTokenService.hash("other"), null, NOW, NOW.plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHash(RefreshTokenService.hash("raw"))).thenReturn(Optional.of(token));
        when(refreshTokenRepository.save(token)).thenThrow(new ObjectOptimisticLockingFailureException(RefreshToken.class, 1L));
        when(refreshTokenRepository.findByFamilyId("family-1")).thenReturn(List.of(token, sibling));

        assertThrows(RefreshRejectedException.class, () -> service.consume("raw"));

        assertNotNull(token.getRevokedAt());
        assertNotNull(sibling.getRevokedAt());
        verify(refreshTokenRepository).saveAll(List.of(token, sibling));
    }

    /**
     * Rule (review finding 2): refresh keeps the sign-in's family and selected profile.
     * Sends: refresh("raw") where consume returns a token of family "family-1", profile 3, user 7.
     * Expects: TokenService.createToken(user, "family-1", 3L) and its result returned.
     */
    @Test
    void refresh_passesFamilyAndProfileOn() throws Exception {
        AuthService authService = authService();
        RefreshToken used = new RefreshToken(7L, "family-1", "h", 3L, NOW, NOW.plusSeconds(3600));
        User user = new User("debra_s", "debra@example.test", "hash", "US", Role.USER);
        TokenResponse expected = new TokenResponse("access", "Bearer", 900, "next", NOW.plusSeconds(3600));
        when(refreshTokenService.consume("raw")).thenReturn(used);
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(tokenService.createToken(user, "family-1", 3L)).thenReturn(expected);

        assertSame(expected, authService.refresh("raw"));
    }

    /**
     * EDGE CASE (review finding 2): a refresh token whose account no longer exists is refused.
     * Sends: refresh("raw") where the token's user 7 is not found.
     * Expects: RefreshRejectedException; no token created.
     */
    @Test
    void refresh_forDeletedAccount_isRejected() {
        AuthService authService = authService();
        when(refreshTokenService.consume("raw")).thenReturn(new RefreshToken(7L, "family-1", "h", null, NOW, NOW.plusSeconds(3600)));
        when(userRepository.findById(7L)).thenReturn(Optional.empty());

        assertThrows(RefreshRejectedException.class, () -> authService.refresh("raw"));
    }

    /** @return an AuthService over the mocks (the constructor hashes a dummy value once) */
    private AuthService authService() {
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("{bcrypt}dummy");
        // Run 09: a Mockito mock answers 0 (not null) for a Long, so say "no single profile"
        // explicitly; login then issues createToken(user) exactly as before.
        lenient().when(profileService.singleProfileId(any())).thenReturn(null);
        return new AuthService(userRepository, passwordEncoder, tokenService, refreshTokenService, auditService,
                profileService, Clock.fixed(NOW, ZoneOffset.UTC), 10, 15, 30);
    }
}
