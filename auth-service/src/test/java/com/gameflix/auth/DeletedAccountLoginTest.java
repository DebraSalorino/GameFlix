package com.gameflix.auth;

import com.gameflix.auth.dto.LegacyLoginRequest;
import com.gameflix.auth.dto.LoginRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Proves that an account being deleted, or already anonymized, cannot sign in or refresh, even
 * with the right password (run 24-account-deletion, spec.md contract "Sign-in", AC-2; idea.md
 * "Behavior" 2; docs/SPEC-R2.md section 4.6; REQ-DAT-009).
 *
 * <p>Where it sits: a unit test of {@link AuthService} built like {@code AuthServiceTest}: the
 * repository, encoder, token services, audit and profile services are Mockito mocks; no Spring
 * and no database. The refusal must be the same generic exception as a wrong password, after the
 * one bcrypt check, so nothing reveals that the account is being deleted.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class DeletedAccountLoginTest {

    /** What the fake password encoder returns for every "hash this" call. */
    private static final String FAKE_HASH = "{bcrypt}fake-hash-for-tests";

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");
    private static final Long USER_ID = 12L;
    private static final String PASSWORD = "correct-horse-battery-1";

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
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

    @Mock
    private ProfileService profileService;

    private AuthService authService;

    /**
     * Builds AuthService exactly as AuthServiceTest does: the encoder answers FAKE_HASH (the
     * constructor hashes a dummy value), a fixed clock, and the lockout settings 10 / 15 / 30.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn(FAKE_HASH);
        // lenient(): a refused sign-in never asks for the profile; that unused answer is fine.
        lenient().when(profileService.singleProfileId(any())).thenReturn(null);
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        authService = new AuthService(userRepository, passwordEncoder, tokenService, refreshTokenService, auditService,
                profileService, fixedClock, 10, 15, 30);
    }

    /**
     * Rule AC-2 (idea.md "Behavior" 2: sign-in is refused with the generic 401): an account
     * waiting for deletion cannot sign in, even with the right password.
     * Sends: login(debra@example.com, right password) for a PENDING_DELETION account.
     * Expects: InvalidCredentialsException; exactly one bcrypt check; no token created.
     */
    @Test
    void login_pendingDeletion_isRefusedWithGenericException() {
        User user = pendingDeletionUser();
        when(userRepository.findByEmail("debra@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(PASSWORD, FAKE_HASH)).thenReturn(true);

        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("debra@example.com", PASSWORD)));

        // SECURITY: the one bcrypt check still happens, so timing reveals nothing.
        verify(passwordEncoder, times(1)).matches(PASSWORD, FAKE_HASH);
        verify(tokenService, never()).createToken(any());
        verify(tokenService, never()).createToken(any(), any(), any());
    }

    /**
     * Rule AC-2: an anonymized account cannot sign in either, even if its (replaced) password
     * hash were to match.
     * Sends: login(email, password) for an ANONYMIZED account whose hash matches.
     * Expects: InvalidCredentialsException; no token created.
     */
    @Test
    void login_anonymized_isRefusedWithGenericException() {
        User user = anonymizedUser();
        when(userRepository.findByEmail("debra@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(PASSWORD, "unusable-hash")).thenReturn(true);

        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("debra@example.com", PASSWORD)));

        verify(tokenService, never()).createToken(any());
        verify(tokenService, never()).createToken(any(), any(), any());
    }

    /**
     * Rule AC-2 (spec.md contract: legacyLogin too): the legacy sign-in refuses a
     * PENDING_DELETION account with the right password.
     * Sends: legacyLogin(debra_s, right password).
     * Expects: InvalidCredentialsException after exactly one bcrypt check.
     */
    @Test
    void legacyLogin_pendingDeletion_isRefusedWithGenericException() {
        User user = pendingDeletionUser();
        when(userRepository.findByUsername("debra_s")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(PASSWORD, FAKE_HASH)).thenReturn(true);

        assertThrows(InvalidCredentialsException.class,
                () -> authService.legacyLogin(new LegacyLoginRequest("debra_s", PASSWORD)));

        verify(passwordEncoder, times(1)).matches(PASSWORD, FAKE_HASH);
    }

    /**
     * Rule AC-2 (spec.md contract: refresh): a refresh token of a PENDING_DELETION account gives
     * no new tokens.
     * Sends: refresh("raw-refresh") whose token row belongs to the PENDING_DELETION account 12.
     * Expects: RefreshRejectedException; no token created.
     */
    @Test
    void refresh_pendingDeletion_isRefused() {
        User user = pendingDeletionUser();
        RefreshToken row = new RefreshToken(USER_ID, "family-1", "hash", null, NOW.minusSeconds(60),
                NOW.plusSeconds(3600));
        when(refreshTokenService.consume("raw-refresh")).thenReturn(row);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThrows(RefreshRejectedException.class, () -> authService.refresh("raw-refresh"));

        verify(tokenService, never()).createToken(any(), any(), any());
    }

    /**
     * Rule AC-2: a refresh token of an ANONYMIZED account gives no new tokens.
     * Sends: refresh("raw-refresh") whose token row belongs to the ANONYMIZED account 12.
     * Expects: RefreshRejectedException; no token created.
     */
    @Test
    void refresh_anonymized_isRefused() {
        User user = anonymizedUser();
        RefreshToken row = new RefreshToken(USER_ID, "family-1", "hash", null, NOW.minusSeconds(60),
                NOW.plusSeconds(3600));
        when(refreshTokenService.consume("raw-refresh")).thenReturn(row);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThrows(RefreshRejectedException.class, () -> authService.refresh("raw-refresh"));

        verify(tokenService, never()).createToken(any(), any(), any());
    }

    /** @return account 12 "debra_s" that asked for deletion an hour ago */
    private User pendingDeletionUser() {
        User user = new User("debra_s", "debra@example.com", FAKE_HASH, "US", Role.USER);
        ReflectionTestUtils.setField(user, "id", USER_ID);
        user.requestDeletion(NOW.minusSeconds(3600), "a".repeat(64));
        return user;
    }

    /** @return account 12 after anonymization, with the replacement hash "unusable-hash" */
    private User anonymizedUser() {
        User user = new User("debra_s", "debra@example.com", FAKE_HASH, "US", Role.USER);
        ReflectionTestUtils.setField(user, "id", USER_ID);
        user.requestDeletion(NOW.minusSeconds(20L * 24 * 3600), "a".repeat(64));
        user.anonymize("unusable-hash");
        return user;
    }
}
