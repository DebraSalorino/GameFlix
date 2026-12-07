package com.gameflix.auth;

import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import java.util.Map;
import com.gameflix.auth.dto.LegacyLoginRequest;
import com.gameflix.auth.dto.LoginRequest;
import com.gameflix.auth.dto.TokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for account lockout (run 05-lockout, SPEC-R2 section 4.2, REQ-ACC-023 and 025, D-69).
 * Each test is one acceptance criterion (AC-1 to AC-8) of {@code work/active/05-lockout/spec.md}.
 *
 * <p>Where it sits: these tests call {@link AuthService#login} and {@link AuthService#legacyLogin}
 * directly, with Mockito stand-ins for the repository, the password encoder, the token service and
 * the audit service. No Spring, no database.
 *
 * <p>Time travel: the lockout rules read "now" from a {@link Clock}. Each login attempt builds a
 * NEW AuthService with a clock fixed at the moment we want, but always uses the SAME {@link User}
 * object, because the failure count, the window start and the lock time are stored in the User.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test and
// fail a test that sets up a stub it never uses (lenient() below switches that off where needed).
@ExtendWith(MockitoExtension.class)
class LockoutTest {

    /** The stored bcrypt hash of the test account (a fake value; the encoder is a mock). */
    private static final String HASH = "{bcrypt}stored-hash-for-debra";

    /** What the fake encoder returns for the "dummy hash" AuthService makes in its constructor. */
    private static final String DUMMY_HASH = "{bcrypt}dummy-hash-for-unknown-accounts";

    private static final String EMAIL = "debra@example.test";
    private static final String USERNAME = "debra_s";
    private static final String RIGHT_PASSWORD = "correct-horse-battery";
    private static final String WRONG_PASSWORD = "wrong-password-123";
    private static final String UNKNOWN_EMAIL = "nobody@example.test";

    /** The moment the first attempt of every test happens. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    /** The three lockout settings from spec.md (gameflix.lockout.*). */
    private static final int MAX_FAILURES = 10;
    private static final int WINDOW_MINUTES = 15;
    private static final int LOCK_MINUTES = 30;

    // @Mock: Mockito builds a stand-in for this type that does only what a test tells it to.
    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TokenService tokenService;

    // A stand-in for the refresh-token store, which these tests do not use (run 06).
    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private AuditService auditService;

    // Run 09-profiles-api: AuthService now also creates the default profile at registration.
    @Mock
    private ProfileService profileService;

    /** The one test account; its lockout state carries over between the per-moment services. */
    private User user;

    /** The token the fake TokenService hands out for the test account. */
    private TokenResponse token;

    /**
     * Runs before every test: builds the account with id 7 and teaches the mocks their answers.
     * The stubs are lenient because not every test uses every one of them.
     *
     * @throws Exception if the id cannot be set by reflection
     */
    @BeforeEach
    void setUp() throws Exception {
        user = new User(USERNAME, EMAIL, HASH, "US", Role.USER);
        setId(user, 7L);
        // Run 09: a Mockito mock answers 0 (not null) for a Long, so say "no single profile"
        // explicitly; login then issues createToken(user) exactly as before.
        lenient().when(profileService.singleProfileId(any())).thenReturn(null);
        token = new TokenResponse("fake.jwt.value", "Bearer", 900);

        // AuthService's constructor hashes a random value once (the dummy hash for unknown accounts).
        lenient().when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);

        // The fake encoder accepts only the right password against the stored hash.
        lenient().when(passwordEncoder.matches(anyString(), anyString())).thenAnswer(invocation -> {
            String rawPassword = invocation.getArgument(0);
            String storedHash = invocation.getArgument(1);
            return RIGHT_PASSWORD.equals(rawPassword) && HASH.equals(storedHash);
        });

        // Both lookups find the same User object, so its state survives between attempts.
        lenient().when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        lenient().when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        lenient().when(userRepository.findByEmail(UNKNOWN_EMAIL)).thenReturn(Optional.empty());

        // save hands back what it was given, as the real repository does.
        lenient().when(userRepository.save(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        lenient().when(tokenService.createToken(user)).thenReturn(token);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Builds an AuthService whose clock is stopped at the given moment.
     *
     * @param now the instant the service reads as "now"
     * @return a new service sharing this test's mocks
     */
    private AuthService service(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new AuthService(userRepository, passwordEncoder, tokenService, refreshTokenService, auditService, profileService, clock,
                MAX_FAILURES, WINDOW_MINUTES, LOCK_MINUTES);
    }

    /**
     * Sets the private {@code id} field, which normally only the database fills in.
     *
     * @param target the user to change
     * @param id     the id to give it
     * @throws Exception if the field does not exist or cannot be opened
     */
    private static void setId(User target, Long id) throws Exception {
        Field idField = User.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(target, id);
    }

    /**
     * Sends one wrong-password login at the given moment and checks it is refused.
     *
     * @param now when the attempt happens
     */
    private void wrongLoginAt(Instant now) {
        AuthService authService = service(now);
        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest(EMAIL, WRONG_PASSWORD)));
    }

    /**
     * Sends ten wrong-password logins one second apart, starting at T0 (the last one at T0 + 9 s).
     *
     * @return the moment of the tenth attempt
     */
    private Instant tenWrongLogins() {
        Instant attemptTime = T0;
        for (int attempt = 0; attempt < 10; attempt++) {
            attemptTime = T0.plusSeconds(attempt);
            wrongLoginAt(attemptTime);
        }
        return attemptTime;
    }

    // ------------------------------------------------------------------ tests

    /**
     * AC-1. Rule: fewer than ten failures do not lock, and a success clears the count (rule 4).
     * Sends: 9 wrong passwords at T0, then the right password at T0 + 1 s.
     * Expects: each wrong attempt throws InvalidCredentialsException; the right one returns the
     * token from TokenService; the failure count is 0 afterwards.
     */
    @Test
    void nineFailuresThenRightPassword_succeeds_andCountResets() {
        for (int attempt = 0; attempt < 9; attempt++) {
            wrongLoginAt(T0);
        }

        TokenResponse result = service(T0.plusSeconds(1)).login(new LoginRequest(EMAIL, RIGHT_PASSWORD));

        assertSame(token, result);
        assertEquals(0, user.getFailedLoginCount());
    }

    /**
     * AC-2. Rule: the tenth failure inside the window locks the account for 30 minutes, and a
     * locked account refuses even the right password with the generic error (rules 3 and 5, D-69).
     * Sends: 10 wrong passwords at T0 .. T0 + 9 s, then the right password 1 s after the tenth.
     * Expects: lockedUntil = time of the tenth attempt + 30 min; the right password throws
     * InvalidCredentialsException with the generic message; no token is ever created.
     */
    @Test
    void tenFailuresInsideWindow_locks_andRightPasswordIsRefused() {
        Instant tenthAttempt = tenWrongLogins();

        assertEquals(tenthAttempt.plus(Duration.ofMinutes(30)), user.getLockedUntil());

        AuthService oneSecondLater = service(tenthAttempt.plusSeconds(1));
        InvalidCredentialsException error = assertThrows(InvalidCredentialsException.class,
                () -> oneSecondLater.login(new LoginRequest(EMAIL, RIGHT_PASSWORD)));
        assertEquals("Invalid email or password", error.getMessage());

        // SECURITY: a locked account must never reach the code that issues tokens.
        verify(tokenService, never()).createToken(any(User.class));
    }

    /**
     * AC-3. Rule: the lock ends on its own after 30 minutes (rule 3 only applies while
     * lockedUntil is after now).
     * Sends: 10 wrong passwords, then the right password 31 minutes after the lock began.
     * Expects: the token from TokenService.
     */
    @Test
    void thirtyOneMinutesAfterLock_rightPasswordSucceeds() {
        Instant lockTime = tenWrongLogins();

        TokenResponse result = service(lockTime.plus(Duration.ofMinutes(31)))
                .login(new LoginRequest(EMAIL, RIGHT_PASSWORD));

        assertSame(token, result);
    }

    /**
     * AC-4. Rule: failures only count inside a 15-minute window; a failure after the window has
     * passed starts a new window with count 1 (rule 5).
     * Sends: 9 wrong passwords at T0, then a 10th wrong password at T0 + 16 min.
     * Expects: not locked (lockedUntil null), count 1, window start T0 + 16 min.
     */
    @Test
    void tenthFailureAfterWindow_startsNewWindow_andDoesNotLock() {
        for (int attempt = 0; attempt < 9; attempt++) {
            wrongLoginAt(T0);
        }
        Instant sixteenMinutesLater = T0.plus(Duration.ofMinutes(16));

        wrongLoginAt(sixteenMinutesLater);

        assertNull(user.getLockedUntil());
        assertEquals(1, user.getFailedLoginCount());
        assertEquals(sixteenMinutesLater, user.getFailedLoginWindowStart());
    }

    /**
     * AC-5. Rule: the legacy POST /login (legacyLogin) shares the same lockout rules.
     * Sends: legacyLogin("debra_s", wrong password) 10 times one second apart, then the right
     * password one second after the tenth.
     * Expects: every call throws InvalidCredentialsException, including the right password.
     */
    @Test
    void legacyLogin_tenFailures_locks_andRightPasswordIsRefused() {
        Instant attemptTime = T0;
        for (int attempt = 0; attempt < 10; attempt++) {
            attemptTime = T0.plusSeconds(attempt);
            AuthService authService = service(attemptTime);
            assertThrows(InvalidCredentialsException.class,
                    () -> authService.legacyLogin(new LegacyLoginRequest(USERNAME, WRONG_PASSWORD)));
        }
        assertNotNull(user.getLockedUntil());

        AuthService oneSecondLater = service(attemptTime.plusSeconds(1));
        assertThrows(InvalidCredentialsException.class,
                () -> oneSecondLater.legacyLogin(new LegacyLoginRequest(USERNAME, RIGHT_PASSWORD)));
    }

    /**
     * AC-6. Rule: every refusal runs exactly one password comparison (rules 1 and 2), so timing
     * does not reveal whether an account exists or is locked.
     * Sends: one wrong login; then (after locking) one locked login with the right password; then
     * one login for an unknown email.
     * Expects: each of the three adds exactly one passwordEncoder.matches call (the locked one
     * against the stored hash, the unknown one against the dummy hash).
     */
    @Test
    void everyRefusal_runsExactlyOneHashComparison() {
        // Step 1: one wrong password for a real, unlocked account.
        wrongLoginAt(T0);
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());

        // Step 2: lock the account with nine more failures, then forget the calls so far.
        for (int attempt = 1; attempt < 10; attempt++) {
            wrongLoginAt(T0.plusSeconds(attempt));
        }
        assertNotNull(user.getLockedUntil());
        clearInvocations(passwordEncoder);

        // Step 3: the right password while locked still costs exactly one comparison.
        AuthService whileLocked = service(T0.plusSeconds(10));
        assertThrows(InvalidCredentialsException.class,
                () -> whileLocked.login(new LoginRequest(EMAIL, RIGHT_PASSWORD)));
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());
        verify(passwordEncoder, times(1)).matches(RIGHT_PASSWORD, HASH);
        clearInvocations(passwordEncoder);

        // Step 4: an unknown email costs one comparison against the dummy hash.
        AuthService later = service(T0.plusSeconds(11));
        assertThrows(InvalidCredentialsException.class,
                () -> later.login(new LoginRequest(UNKNOWN_EMAIL, RIGHT_PASSWORD)));
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());
        verify(passwordEncoder, times(1)).matches(RIGHT_PASSWORD, DUMMY_HASH);
    }

    /**
     * AC-7. Rule: a lock writes exactly one ACCOUNT_LOCKED audit row with the user id as the
     * resource id (rule 5); failures that do not lock write none.
     * Sends: 9 wrong passwords (check: no audit), then a 10th (check: one audit row).
     * Expects: record(actor, "ACCOUNT_LOCKED", "USER", "7", SUCCESS, null, {...}) exactly once.
     */
    @Test
    void lock_writesOneAccountLockedAuditRow() {
        for (int attempt = 0; attempt < 9; attempt++) {
            wrongLoginAt(T0.plusSeconds(attempt));
        }
        verify(auditService, never()).record(any(), eq("ACCOUNT_LOCKED"), any(), any(), any(), any(), any());

        wrongLoginAt(T0.plusSeconds(9));

        verify(auditService, times(1)).record(any(AuditActor.class), eq("ACCOUNT_LOCKED"), eq("USER"),
                eq("7"), eq(AuditOutcome.SUCCESS), isNull(), anyMap());
    }

    /**
     * AC-8. Rule: a login for an unknown email counts nothing and saves nothing (rule 1); the
     * response is the same generic error.
     * Sends: login("nobody@example.test", any password).
     * Expects: InvalidCredentialsException "Invalid email or password"; userRepository.save is
     * never called; the audit service is never called.
     */
    @Test
    void unknownEmail_countsAndSavesNothing() {
        AuthService authService = service(T0);

        InvalidCredentialsException error = assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest(UNKNOWN_EMAIL, WRONG_PASSWORD)));

        assertEquals("Invalid email or password", error.getMessage());
        verify(userRepository, never()).save(any());
        verifyNoInteractions(auditService);
    }

    // ------------------------------------------------------------------ added after the review

    /**
     * D-83. Rule: a wrong password during a lock is refused but not counted and does not extend it.
     * Sends: ten wrong passwords (locks), then one more wrong password one minute later.
     * Expects: lock time unchanged, count 0, no window, no extra save, still one audit row.
     */
    @Test
    void wrongPasswordDuringLock_isNotCounted_andDoesNotExtendLock() {
        Instant tenth = tenWrongLogins();
        Instant lockedUntil = user.getLockedUntil();
        clearInvocations(userRepository, auditService);

        wrongLoginAt(tenth.plus(Duration.ofMinutes(1)));

        assertEquals(lockedUntil, user.getLockedUntil());
        assertEquals(0, user.getFailedLoginCount());
        assertNull(user.getFailedLoginWindowStart());
        verify(userRepository, never()).save(any());
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /**
     * Boundary. Rule (assumptions.md item 3): a failure exactly 15 minutes after the window began
     * still belongs to that window; one millisecond later a new window starts.
     * Sends: a wrong password at T0, then one at T0 + 15 min, then one at T0 + 30 min + 1 ms.
     * Expects: count 2 after the second, then 1 with a new window start after the third.
     */
    @Test
    void failureAtExactlyFifteenMinutes_countsInSameWindow() {
        wrongLoginAt(T0);
        wrongLoginAt(T0.plus(Duration.ofMinutes(15)));
        assertEquals(2, user.getFailedLoginCount());
        assertEquals(T0, user.getFailedLoginWindowStart());

        Instant later = T0.plus(Duration.ofMinutes(15)).plus(Duration.ofMinutes(15)).plusMillis(1);
        wrongLoginAt(later);
        assertEquals(1, user.getFailedLoginCount());
        assertEquals(later, user.getFailedLoginWindowStart());
    }

    /**
     * Rule: after a lock ends, the next wrong password starts a fresh count at 1.
     * Sends: ten wrong passwords (locks), then one wrong password 31 minutes later.
     * Expects: count 1, window starting at that attempt, not locked again.
     */
    @Test
    void wrongPasswordAfterLockExpires_startsFreshCount() {
        Instant tenth = tenWrongLogins();
        Instant afterLock = tenth.plus(Duration.ofMinutes(31));

        wrongLoginAt(afterLock);

        assertEquals(1, user.getFailedLoginCount());
        assertEquals(afterLock, user.getFailedLoginWindowStart());
        assertTrue(user.getLockedUntil().isBefore(afterLock));
    }

    /**
     * Rule 4: a success after failures is saved, so the cleared count reaches the database.
     * Sends: one wrong password, then the right one.
     * Expects: userRepository.save called for the success (twice in total).
     */
    @Test
    void successAfterFailures_savesClearedCount() {
        wrongLoginAt(T0);
        clearInvocations(userRepository);

        service(T0.plusSeconds(1)).login(new LoginRequest(EMAIL, RIGHT_PASSWORD));

        verify(userRepository, times(1)).save(user);
        assertEquals(0, user.getFailedLoginCount());
    }

    /**
     * AC-7 pinned. Rule: the lock's audit row has the system as actor and the lock end as its only field.
     * Sends: ten wrong passwords.
     * Expects: record(system actor, ACCOUNT_LOCKED, USER, "7", SUCCESS, null, {lockedUntil: <tenth + 30 min>}).
     */
    @Test
    void lockAuditRow_hasSystemActorAndLockEnd() {
        Instant tenth = tenWrongLogins();

        verify(auditService).record(eq(AuditActor.system()), eq("ACCOUNT_LOCKED"), eq("USER"), eq("7"),
                eq(AuditOutcome.SUCCESS), isNull(),
                eq(Map.of("lockedUntil", tenth.plus(Duration.ofMinutes(30)).toString())));
    }

    /**
     * Review finding 1. Rule: when a parallel login saved the account first (optimistic locking),
     * the failure is applied to a fresh copy, so every checked guess is counted.
     * Sends: a wrong password whose first save is refused with ObjectOptimisticLockingFailureException;
     * findById then returns a copy that already has 4 failures in the same window.
     * Expects: the fresh copy is saved with count 5.
     */
    @Test
    void parallelSaveConflict_reloadsAndCountsOnFreshCopy() throws Exception {
        User fresh = new User(USERNAME, EMAIL, HASH, "US", Role.USER);
        setId(fresh, 7L);
        fresh.recordFailedLogin(T0, 4);
        when(userRepository.save(user)).thenThrow(new ObjectOptimisticLockingFailureException(User.class, 7L));
        when(userRepository.findById(7L)).thenReturn(Optional.of(fresh));

        wrongLoginAt(T0.plusSeconds(5));

        assertEquals(5, fresh.getFailedLoginCount());
        verify(userRepository).save(fresh);
    }
}
