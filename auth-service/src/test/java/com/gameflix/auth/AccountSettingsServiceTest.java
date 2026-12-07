package com.gameflix.auth;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import com.gameflix.auth.dto.MarketingConsentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AccountSettingsService} (run 07-password-and-consent, spec.md AC-1, AC-2
 * and AC-5; docs/SPEC-R2.md sections 4.3 and 4.5; REQ-ACC-029, 031; REQ-DAT-016 to 019).
 *
 * <p>Where it sits: {@code AccountSettingsController} calls this service for
 * {@code PUT /api/v1/users/me/password} and {@code PUT /api/v1/users/me/marketing-consent}.
 * Here it is called directly, with Mockito stand-ins for the user repository, the password
 * encoder, the refresh-token service and the audit service. No Spring, no database. "Now" comes
 * from a fixed {@link Clock}; to move time forward a test builds a second service with a later
 * clock over the same {@link User} object.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AccountSettingsServiceTest {

    /** The moment every test starts at. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    /** The stored hash of the test account (a fake value; the encoder is a mock). */
    private static final String STORED_HASH = "STOREDHASH";

    /** What the fake encoder returns for the new password. */
    private static final String NEW_HASH = "NEWHASH";

    private static final String CURRENT_PASSWORD = "correct-horse-battery-1";
    private static final String NEW_PASSWORD = "new-horse-battery-22";

    /** The consent policy version from SPEC-R2 section 4.5. */
    private static final String POLICY_VERSION = "2026-12";

    // @Mock: Mockito builds a stand-in for this type that does only what a test tells it to.
    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private AuditService auditService;

    /** The one test account (id 7); its state carries over between the per-moment services. */
    private User user;

    /**
     * Runs before every test: builds the account with id 7 and teaches the repository to find
     * and save it. The stubs are lenient because not every test uses both.
     *
     * @throws Exception if the id cannot be set by reflection
     */
    @BeforeEach
    void setUp() throws Exception {
        user = new User("debra_s", "debra@example.test", STORED_HASH, "US", Role.USER);
        setId(user, 7L);

        // findById finds the same User object every time, so its state survives between calls.
        lenient().when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        // save hands back what it was given, as the real repository does.
        lenient().when(userRepository.save(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    // ------------------------------------------------------------------ AC-1 password change

    /**
     * Rule AC-1: the right current password changes the stored hash, ends every sign-in (all
     * refresh tokens revoked) and writes one PASSWORD_CHANGED audit row with no secret in it;
     * the current password is checked exactly once.
     * Sends: changePassword(7, "correct-horse-battery-1", "new-horse-battery-22") where the
     * encoder accepts the current password against "STOREDHASH" and encodes the new one as "NEWHASH".
     * Expects: user.getPassword() is "NEWHASH"; the user is saved; revokeAllForUser(7) is called;
     * audit record(actor user 7, "PASSWORD_CHANGED", "USER", "7", SUCCESS, ...) whose maps are
     * null or hold no key naming a password or hash; matches was called once.
     */
    @Test
    void changePassword_rightCurrent_storesNewHash_revokesAllTokens_audits() {
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn(NEW_HASH);

        serviceAt(T0).changePassword(7L, CURRENT_PASSWORD, NEW_PASSWORD);

        // The new hash replaced the old one and was saved.
        assertEquals(NEW_HASH, user.getPassword());
        verify(userRepository).save(user);

        // SECURITY: every refresh token of the user is revoked, so every other sign-in ends.
        verify(refreshTokenService).revokeAllForUser(7L);

        // One audit row for the change, by user 7, with no secret in its maps.
        ArgumentCaptor<AuditActor> actorCaptor = ArgumentCaptor.forClass(AuditActor.class);
        ArgumentCaptor<Map<String, Object>> beforeCaptor = mapCaptor();
        ArgumentCaptor<Map<String, Object>> afterCaptor = mapCaptor();
        verify(auditService).record(actorCaptor.capture(), eq("PASSWORD_CHANGED"), eq("USER"), eq("7"),
                eq(AuditOutcome.SUCCESS), beforeCaptor.capture(), afterCaptor.capture());
        assertEquals(7L, actorCaptor.getValue().userId());
        assertNoSecretKeys(beforeCaptor.getValue());
        assertNoSecretKeys(afterCaptor.getValue());

        // The current password is checked exactly once (no second, timing-revealing comparison).
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());
    }

    // ------------------------------------------------------------------ AC-2 wrong current password

    /**
     * Rule AC-2: a wrong current password is refused and nothing changes.
     * Sends: changePassword(7, "wrong-password-123", "new-horse-battery-22") where the encoder
     * refuses the current password.
     * Expects: CurrentPasswordIncorrectException; the hash is still "STOREDHASH"; no save, no
     * token revocation, no audit row.
     */
    @Test
    void changePassword_wrongCurrent_throws_andChangesNothing() {
        when(passwordEncoder.matches("wrong-password-123", STORED_HASH)).thenReturn(false);
        AccountSettingsService service = serviceAt(T0);

        assertThrows(CurrentPasswordIncorrectException.class,
                () -> service.changePassword(7L, "wrong-password-123", NEW_PASSWORD));

        // Nothing was written anywhere.
        assertEquals(STORED_HASH, user.getPassword());
        verify(userRepository, never()).save(any(User.class));
        verify(refreshTokenService, never()).revokeAllForUser(anyLong());
        verifyNoInteractions(auditService);
    }

    // ------------------------------------------------------------------ AC-5 marketing consent

    /**
     * Rule AC-5: consent granted, then withdrawn an hour later, stores both times; each change
     * answers with its own time and the policy version and writes its own audit row.
     * Sends: at T0 setMarketingConsent(7, "USER", true); at T0 + 1 h setMarketingConsent(7, "USER", false).
     * Expects: first response {granted true, changedAt T0, policyVersion "2026-12"}; the user has
     * consent, consent time T0, version "2026-12"; audit CONSENT_GRANTED. Second response
     * {granted false, changedAt T0 + 1 h}; the user no longer has consent, withdrawal time
     * T0 + 1 h, the grant time still T0; audit CONSENT_WITHDRAWN. The user is saved both times.
     */
    @Test
    void marketingConsent_grantedThenWithdrawn_storesBothTimes_andAuditsEach() {
        Instant oneHourLater = T0.plus(Duration.ofHours(1));

        // Grant at T0.
        MarketingConsentResponse granted = serviceAt(T0).setMarketingConsent(7L, "USER", true);

        assertTrue(granted.granted());
        assertEquals(T0, granted.changedAt());
        assertEquals(POLICY_VERSION, granted.policyVersion());
        assertTrue(user.hasMarketingConsent());
        assertEquals(T0, user.getMarketingConsentAt());
        assertEquals(POLICY_VERSION, user.getMarketingConsentPolicyVersion());
        verify(auditService).record(any(AuditActor.class), eq("CONSENT_GRANTED"), eq("USER"), eq("7"),
                eq(AuditOutcome.SUCCESS), any(), any());

        // Withdraw an hour later.
        MarketingConsentResponse withdrawn = serviceAt(oneHourLater).setMarketingConsent(7L, "USER", false);

        assertFalse(withdrawn.granted());
        assertEquals(oneHourLater, withdrawn.changedAt());
        assertFalse(user.hasMarketingConsent());
        assertEquals(oneHourLater, user.getMarketingConsentWithdrawnAt());
        // The grant time stays as evidence of when consent was given (REQ-DAT-017).
        assertEquals(T0, user.getMarketingConsentAt());
        verify(auditService).record(any(AuditActor.class), eq("CONSENT_WITHDRAWN"), eq("USER"), eq("7"),
                eq(AuditOutcome.SUCCESS), any(), any());

        // Both changes were saved.
        verify(userRepository, times(2)).save(user);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Builds an AccountSettingsService whose clock is stopped at the given moment.
     *
     * @param now the instant the service reads as "now"
     * @return a new service sharing this test's mocks
     */
    private AccountSettingsService serviceAt(Instant now) {
        return new AccountSettingsService(userRepository, passwordEncoder, refreshTokenService, auditService,
                Clock.fixed(now, ZoneOffset.UTC));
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
     * A captor for the audit maps. Java cannot write {@code Map<String, Object>.class}, so the
     * plain {@code Map.class} is cast once here.
     *
     * @return a new captor
     */
    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> mapCaptor() {
        return ArgumentCaptor.forClass((Class<Map<String, Object>>) (Class<?>) Map.class);
    }

    /**
     * Fails if an audit map has a key naming a password or a hash. A null map is fine.
     *
     * @param fields the before or after map of an audit row
     */
    private static void assertNoSecretKeys(Map<String, Object> fields) {
        if (fields == null) {
            return;
        }
        for (String key : fields.keySet()) {
            String lower = key.toLowerCase();
            assertFalse(lower.contains("password"), "audit map must not name a password: " + key);
            assertFalse(lower.contains("hash"), "audit map must not name a hash: " + key);
        }
    }

    /**
     * Run 07 review. Rule: if a parallel login saved the account first (optimistic locking), the
     * new hash is applied to a fresh copy instead of failing with a 500.
     * Sends: changePassword where the first save throws ObjectOptimisticLockingFailureException and
     * findById then returns a fresh copy of the account.
     * Expects: the fresh copy is saved with "NEWHASH"; tokens revoked; exactly one bcrypt check.
     */
    @Test
    void changePassword_afterParallelSave_retriesOnFreshCopy() throws Exception {
        User fresh = new User("debra_s", "debra@example.test", STORED_HASH, "US", Role.USER);
        setId(fresh, 7L);
        when(userRepository.findById(7L)).thenReturn(Optional.of(user), Optional.of(fresh));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("NEWHASH");
        when(userRepository.save(user)).thenThrow(new ObjectOptimisticLockingFailureException(User.class, 7L));

        serviceAt(T0).changePassword(7L, CURRENT_PASSWORD, NEW_PASSWORD);

        assertEquals("NEWHASH", fresh.getPassword());
        verify(userRepository).save(fresh);
        verify(refreshTokenService).revokeAllForUser(7L);
        verify(passwordEncoder, times(1)).matches(anyString(), anyString());
    }
}
