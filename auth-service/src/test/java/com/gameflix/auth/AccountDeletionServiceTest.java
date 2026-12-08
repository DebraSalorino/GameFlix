package com.gameflix.auth;

import com.gameflix.auth.dto.DeletionRequest;
import com.gameflix.auth.dto.DeletionResponse;
import com.gameflix.auth.dto.RecoveryRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AccountDeletionService}: asking for deletion, recovering within 14 days,
 * and anonymizing afterwards (run 24-account-deletion, spec.md AC-1 to AC-3; idea.md "Done when"
 * 2 and 5; docs/SPEC-R2.md section 4.6; REQ-DAT-008 to 010, 012 to 015).
 *
 * <p>Where it sits: no Spring and no database. The repositories, the two service clients, the
 * token services, the audit service and the password encoder are Mockito mocks. The transaction
 * template runs on a mock transaction manager, so its callback simply runs. The clock is fixed at
 * {@link #NOW}; {@link #serviceAt} builds a second service with a later clock for the recovery
 * window tests.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
// @MockitoSettings(LENIENT): setUp prepares the account and both clients for every test; tests that
// stop early never ask for them, and lenient means an unused answer is not an error.
@MockitoSettings(strictness = Strictness.LENIENT)
class AccountDeletionServiceTest {

    // The fixed "now" of every test, and the recovery window.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final int RECOVERY_DAYS = 14;

    // The account of idea.md.
    private static final Long USER_ID = 12L;
    private static final String USERNAME = "debra_s";
    private static final String PASSWORD = "correct-horse-battery-1";
    private static final String PASSWORD_HASH = "$2a$10$stored-hash-of-the-password";
    private static final String ACCESS_TOKEN = "user-access-token";
    private static final String SERVICE_TOKEN = "service-token";

    // The fixed messages of the spec.md contract.
    private static final String WRONG_PASSWORD = "Password is incorrect";
    private static final String WRONG_USERNAME = "The username does not match";
    private static final String CANCEL_FIRST = "Cancel your subscription before deleting your account";
    private static final String CODE_NOT_VALID = "That recovery code is not valid";
    private static final String RESTORED = "Your account has been restored. Sign in to continue.";

    // Four groups of five characters from the alphabet without I, L, O, 0 and 1.
    private static final String CODE_PATTERN = "^[A-HJ-NP-Z2-9]{5}(-[A-HJ-NP-Z2-9]{5}){3}$";

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private UserRepository userRepository;

    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private DataExportRepository dataExportRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    @Mock
    private TokenService tokenService;

    @Mock
    private AuditService auditService;

    @Mock
    private PasswordEncoder passwordEncoder;

    private TransactionTemplate transactionTemplate;
    private AccountDeletionService accountDeletionService;
    private User user;

    /**
     * Builds the service at {@link #NOW}. Account 12 "debra_s" is ACTIVE with no subscription;
     * only {@link #PASSWORD} matches its hash; the encoder hashes anything to "new-unusable-hash".
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        // A template over a mock manager: execute(...) just runs the callback (no real database).
        transactionTemplate = new TransactionTemplate(Mockito.mock(PlatformTransactionManager.class));
        accountDeletionService = serviceAt(NOW);

        user = new User(USERNAME, "debra@example.com", PASSWORD_HASH, "US", Role.USER);
        ReflectionTestUtils.setField(user, "id", USER_ID);
        user.grantMarketingConsent(Instant.parse("2026-09-02T10:00:00Z"), "2026-12");
        // Any way of loading the account works for these tests.
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH)).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("new-unusable-hash");

        when(subscriptionClient.exportMyData(ACCESS_TOKEN)).thenReturn(subscriptionsWithStatuses());
        when(tokenService.issueServiceToken(USER_ID)).thenReturn(SERVICE_TOKEN);
    }

    // ------------------------------------------------------------------ requestDeletion: refusals

    /**
     * Rule AC-1 (idea.md failure cases: wrong password → 400).
     * Sends: requestDeletion(12, token, {"wrong-password", "debra_s"}).
     * Expects: RequestRefusedException 400 "Password is incorrect"; the account stays ACTIVE; no
     * call to Subscription, the refresh tokens or the audit log.
     */
    @Test
    void requestDeletion_wrongPassword_is400AndChangesNothing() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest("wrong-password", USERNAME)));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals(WRONG_PASSWORD, refused.getMessage());
        assertUnchanged();
        verifyNoInteractions(subscriptionClient, catalogClient, refreshTokenService, auditService);
    }

    /**
     * Rule AC-1 (idea.md failure cases: wrong username → 400).
     * Sends: requestDeletion(12, token, {right password, "someone_else"}).
     * Expects: RequestRefusedException 400 "The username does not match"; nothing changed or
     * called.
     */
    @Test
    void requestDeletion_wrongUsername_is400AndChangesNothing() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest(PASSWORD, "someone_else")));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals(WRONG_USERNAME, refused.getMessage());
        assertUnchanged();
        verifyNoInteractions(subscriptionClient, catalogClient, refreshTokenService, auditService);
    }

    /**
     * Rule AC-1 (idea.md "Done when" 5: each blocking status gives the 409).
     * Sends: requestDeletion with the right password and username while Subscription reports one
     * subscription in the given status (ACTIVE, GRACE, PAST_DUE). PENDING was in this list until the
     * run 24 review: SPEC-R2 4.6 blocks only a current subscription, and 7.2 does not count an
     * unpaid checkout as current (D-106; see requestDeletion_unpaidCheckout_isAllowed).
     * Expects: RequestRefusedException 409 "Cancel your subscription before deleting your
     * account"; sessions not ended; account ACTIVE; no revoke; no audit.
     *
     * @param status the blocking subscription status
     */
    // @ParameterizedTest + @ValueSource: run this test once for each value listed.
    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "GRACE", "PAST_DUE"})
    void requestDeletion_blockingSubscription_is409(String status) {
        when(subscriptionClient.exportMyData(ACCESS_TOKEN)).thenReturn(subscriptionsWithStatuses("EXPIRED", status));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest(PASSWORD, USERNAME)));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals(CANCEL_FIRST, refused.getMessage());
        verify(subscriptionClient, never()).endAllSessions(anyString());
        assertUnchanged();
        verifyNoInteractions(refreshTokenService, auditService);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1: no subscription, or one CANCELED or EXPIRED, is allowed).
     * Sends: requestDeletion with Subscription reporting subscriptions in CANCELED and EXPIRED.
     * Expects: the account becomes PENDING_DELETION.
     */
    @Test
    void requestDeletion_canceledAndExpiredSubscriptions_areAllowed() {
        when(subscriptionClient.exportMyData(ACCESS_TOKEN)).thenReturn(subscriptionsWithStatuses("CANCELED", "EXPIRED"));

        accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN, new DeletionRequest(PASSWORD, USERNAME));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
    }

    /**
     * Rule (SPEC-R2 4.6 and 7.2; D-106, run 24 review): an unpaid checkout (PENDING) is not a
     * current subscription and has nothing to cancel, so it does not block the deletion.
     * Sends: requestDeletion with Subscription reporting one PENDING subscription.
     * Expects: the account becomes PENDING_DELETION.
     */
    @Test
    void requestDeletion_unpaidCheckout_isAllowed() {
        when(subscriptionClient.exportMyData(ACCESS_TOKEN)).thenReturn(subscriptionsWithStatuses("PENDING"));

        accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN, new DeletionRequest(PASSWORD, USERNAME));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
    }

    /**
     * Rule (run 24 review): an account already being deleted cannot be "deleted" again with an
     * old access token; the recovery code the user was shown keeps working.
     * Sends: requestDeletion twice for the same account (no restore in between).
     * Expects: the second call is RequestRefusedException 409 "This account is already being
     * deleted"; the stored code hash is still the first one.
     */
    @Test
    void requestDeletion_whilePending_is409AndKeepsTheCode() {
        accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN, new DeletionRequest(PASSWORD, USERNAME));
        String firstHash = user.getRecoveryCodeHash();

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest(PASSWORD, USERNAME)));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("This account is already being deleted", refused.getMessage());
        assertEquals(firstHash, user.getRecoveryCodeHash());
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1): an account that never subscribed may be deleted.
     * Sends: requestDeletion with Subscription reporting an empty subscriptions list.
     * Expects: the account becomes PENDING_DELETION.
     */
    @Test
    void requestDeletion_noSubscription_isAllowed() {
        accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN, new DeletionRequest(PASSWORD, USERNAME));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
    }

    /**
     * Rule AC-1 (idea.md failure cases: Subscription unreachable → 503, nothing changes): the
     * subscription check cannot be made.
     * Sends: requestDeletion with exportMyData throwing ExportUnavailableException.
     * Expects: DeletionUnavailableException; account ACTIVE; no revoke; no audit.
     */
    @Test
    void requestDeletion_subscriptionCheckUnavailable_is503AndChangesNothing() {
        when(subscriptionClient.exportMyData(anyString())).thenThrow(ExportUnavailableException.class);

        assertThrows(DeletionUnavailableException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest(PASSWORD, USERNAME)));

        assertUnchanged();
        verifyNoInteractions(refreshTokenService, auditService);
    }

    /**
     * Rule AC-1 (idea.md failure cases): ending the sessions fails.
     * Sends: requestDeletion with endAllSessions throwing DeletionUnavailableException.
     * Expects: DeletionUnavailableException; account ACTIVE; no revoke; no audit.
     */
    @Test
    void requestDeletion_endSessionsUnavailable_is503AndChangesNothing() {
        doThrow(DeletionUnavailableException.class).when(subscriptionClient).endAllSessions(anyString());

        assertThrows(DeletionUnavailableException.class,
                () -> accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                        new DeletionRequest(PASSWORD, USERNAME)));

        assertUnchanged();
        verifyNoInteractions(refreshTokenService, auditService);
    }

    // ------------------------------------------------------------------ requestDeletion: success

    /**
     * Rule AC-1 (idea.md "Behavior" 1): success marks the account PENDING_DELETION at now, ends
     * the sessions with the user's token, revokes every refresh token and audits
     * DELETION_REQUESTED.
     * Sends: requestDeletion(12, "user-access-token", {right password, "debra_s"}).
     * Expects: status PENDING_DELETION; deletionRequestedAt NOW; endAllSessions(token);
     * revokeAllForUser(12); one DELETION_REQUESTED audit row on USER "12" that does not contain
     * the code.
     */
    @Test
    @SuppressWarnings("unchecked")
    void requestDeletion_success_marksPendingAndEndsAccess() {
        DeletionResponse response = accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                new DeletionRequest(PASSWORD, USERNAME));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
        assertEquals(NOW, user.getDeletionRequestedAt());
        verify(subscriptionClient).endAllSessions(ACCESS_TOKEN);
        verify(refreshTokenService).revokeAllForUser(USER_ID);

        // The audit row: action and resource, and the code never appears in it.
        ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(any(AuditActor.class), eq("DELETION_REQUESTED"), eq("USER"), eq("12"),
                eq(AuditOutcome.SUCCESS), before.capture(), after.capture());
        assertFalse(String.valueOf(before.getValue()).contains(response.recoveryCode()));
        assertFalse(String.valueOf(after.getValue()).contains(response.recoveryCode()));
    }

    /**
     * Rule AC-1 (spec.md contract: the code, shown once, only its hash stored): the code has the
     * agreed shape; the stored value is the SHA-256 hex of the code without hyphens, not the code.
     * Sends: requestDeletion with the right password and username.
     * Expects: the code matches ^[A-HJ-NP-Z2-9]{5}(-[A-HJ-NP-Z2-9]{5}){3}$; the stored hash is 64
     * hex characters equal (ignoring case) to sha256Hex(code without hyphens) and differs from
     * the code; recoverableUntil = NOW + 14 days.
     */
    @Test
    void requestDeletion_success_storesOnlyTheCodesHash() {
        DeletionResponse response = accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                new DeletionRequest(PASSWORD, USERNAME));

        String code = response.recoveryCode();
        assertTrue(code.matches(CODE_PATTERN), "unexpected code shape: " + code);

        String stored = user.getRecoveryCodeHash();
        assertEquals(64, stored.length());
        assertTrue(sha256Hex(code.replace("-", "")).equalsIgnoreCase(stored),
                "the stored value must be the SHA-256 hex of the code without hyphens");
        assertNotEquals(code, stored);
        assertFalse(stored.contains(code.replace("-", "")));
        assertEquals(NOW.plus(Duration.ofDays(RECOVERY_DAYS)), response.recoverableUntil());
    }

    /**
     * Rule AC-1: two requests give two different codes (fresh SecureRandom characters).
     * Sends: requestDeletion, recover, requestDeletion again.
     * Expects: the two codes differ.
     */
    @Test
    void requestDeletion_twice_givesDifferentCodes() {
        String first = accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                new DeletionRequest(PASSWORD, USERNAME)).recoveryCode();
        user.restore();
        String second = accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                new DeletionRequest(PASSWORD, USERNAME)).recoveryCode();

        assertNotEquals(first, second);
    }

    // ------------------------------------------------------------------ recover

    /**
     * Rule AC-2 (idea.md "Behavior" 3: recovery within 14 days restores the account).
     * Sends: requestDeletion at NOW, then recover("debra_s", code) 13 days later.
     * Expects: the restored message; status ACTIVE; deletionRequestedAt and recoveryCodeHash
     * null; audit DELETION_RECOVERED.
     */
    @Test
    void recover_insideFourteenDays_restoresTheAccount() {
        String code = requestDeletionNow();

        String message = serviceAt(NOW.plus(Duration.ofDays(13))).recover(new RecoveryRequest(USERNAME, code));

        assertEquals(RESTORED, message);
        assertEquals(AccountStatus.ACTIVE, user.getStatus());
        assertNull(user.getDeletionRequestedAt());
        assertNull(user.getRecoveryCodeHash());
        verify(auditService).record(any(AuditActor.class), eq("DELETION_RECOVERED"), eq("USER"), eq("12"),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-2 (spec.md contract: case and hyphens ignored): the code typed in lower case and
     * without hyphens still works.
     * Sends: recover("debra_s", code lower-cased with hyphens removed) one day after the request.
     * Expects: the restored message; status ACTIVE.
     */
    @Test
    void recover_lowerCaseWithoutHyphens_restoresTheAccount() {
        String code = requestDeletionNow();
        String typed = code.replace("-", "").toLowerCase();

        String message = serviceAt(NOW.plus(Duration.ofDays(1))).recover(new RecoveryRequest(USERNAME, typed));

        assertEquals(RESTORED, message);
        assertEquals(AccountStatus.ACTIVE, user.getStatus());
    }

    /**
     * Rule AC-2 (idea.md failure cases: a late recovery code → 400).
     * Sends: recover with the right code 15 days after the request.
     * Expects: RequestRefusedException 400 "That recovery code is not valid"; still
     * PENDING_DELETION; no DELETION_RECOVERED audit.
     */
    @Test
    void recover_afterFourteenDays_is400() {
        String code = requestDeletionNow();

        assertNotValid(serviceAt(NOW.plus(Duration.ofDays(15))), new RecoveryRequest(USERNAME, code));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
        verify(auditService, never()).record(any(), eq("DELETION_RECOVERED"), any(), any(), any(), any(), any());
    }

    /**
     * Rule AC-2 (spec.md contract: now must be before deletionRequestedAt + 14 days): exactly at
     * the end of the window the code no longer works.
     * Sends: recover with the right code exactly 14 days after the request.
     * Expects: RequestRefusedException 400 "That recovery code is not valid".
     */
    @Test
    void recover_exactlyAtFourteenDays_is400() {
        String code = requestDeletionNow();

        assertNotValid(serviceAt(NOW.plus(Duration.ofDays(RECOVERY_DAYS))), new RecoveryRequest(USERNAME, code));
    }

    /**
     * Rule AC-2 (idea.md failure cases: a wrong recovery code → 400).
     * Sends: recover("debra_s", "AAAAA-BBBBB-CCCCC-DDDDD") one day after the request.
     * Expects: 400 "That recovery code is not valid"; still PENDING_DELETION.
     */
    @Test
    void recover_wrongCode_is400() {
        requestDeletionNow();

        assertNotValid(serviceAt(NOW.plus(Duration.ofDays(1))),
                new RecoveryRequest(USERNAME, "AAAAA-BBBBB-CCCCC-DDDDD"));

        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
    }

    /**
     * Rule AC-2 (spec.md contract: the account must exist): an unknown username gets the same
     * answer as a wrong code.
     * Sends: recover("nobody_here", any code).
     * Expects: 400 "That recovery code is not valid".
     */
    @Test
    void recover_unknownUsername_is400() {
        when(userRepository.findByUsername("nobody_here")).thenReturn(Optional.empty());

        assertNotValid(accountDeletionService, new RecoveryRequest("nobody_here", "AAAAA-BBBBB-CCCCC-DDDDD"));
    }

    /**
     * Rule AC-2 (spec.md contract: the account must be PENDING_DELETION): an ACTIVE account
     * cannot be "recovered".
     * Sends: recover("debra_s", any code) for the ACTIVE account.
     * Expects: 400 "That recovery code is not valid"; no audit.
     */
    @Test
    void recover_activeAccount_is400() {
        assertNotValid(accountDeletionService, new RecoveryRequest(USERNAME, "AAAAA-BBBBB-CCCCC-DDDDD"));

        verifyNoInteractions(auditService);
    }

    // ------------------------------------------------------------------ anonymizeDue

    /**
     * Rule AC-3 (idea.md "Behavior" 4: after 14 days, when both services succeed): the account is
     * anonymized: username deleted-12, email null, a new unusable password hash, consent cleared,
     * status ANONYMIZED; profiles, refresh tokens and exports deleted; audit ACCOUNT_ANONYMIZED by
     * the system.
     * Sends: anonymizeDue(NOW) with account 12 asked for deletion 15 days ago; both internal
     * deletes succeed.
     * Expects: returns 1; both clients called with the service token and id 12; the fields above;
     * deleteByUserId(12) on the three repositories; one ACCOUNT_ANONYMIZED audit row.
     */
    @Test
    void anonymizeDue_bothServicesSucceed_anonymizesTheAccount() {
        user.requestDeletion(NOW.minus(Duration.ofDays(15)), "a".repeat(64));
        dueAccounts(List.of(user));

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(1, anonymized);
        verify(catalogClient).deleteUserData(SERVICE_TOKEN, USER_ID);
        verify(subscriptionClient).deleteUserData(SERVICE_TOKEN, USER_ID);

        assertEquals("deleted-12", user.getUsername());
        assertNull(user.getEmail());
        assertNotEquals(PASSWORD_HASH, user.getPassword());
        assertEquals("new-unusable-hash", user.getPassword());
        assertNull(user.getMarketingConsentAt());
        assertNull(user.getMarketingConsentPolicyVersion());
        assertEquals(AccountStatus.ANONYMIZED, user.getStatus());
        assertNull(user.getRecoveryCodeHash());

        verify(profileRepository).deleteByUserId(USER_ID);
        verify(refreshTokenRepository).deleteByUserId(USER_ID);
        verify(dataExportRepository).deleteByUserId(USER_ID);
        verify(auditService).record(eq(AuditActor.system()), eq("ACCOUNT_ANONYMIZED"), eq("USER"), eq("12"),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-3 (idea.md failure cases: one service failing → stays PENDING_DELETION, retried):
     * Catalog cannot delete.
     * Sends: anonymizeDue(NOW) with a due account; catalogClient.deleteUserData throws.
     * Expects: returns 0; status PENDING_DELETION; username kept; no local deletes; no audit.
     */
    @Test
    void anonymizeDue_catalogFails_keepsTheAccountPending() {
        user.requestDeletion(NOW.minus(Duration.ofDays(15)), "a".repeat(64));
        dueAccounts(List.of(user));
        doThrow(DeletionUnavailableException.class).when(catalogClient).deleteUserData(anyString(), anyLong());

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(0, anonymized);
        assertStillPending();
    }

    /**
     * Rule AC-3 (idea.md failure cases): Subscription cannot delete.
     * Sends: anonymizeDue(NOW) with a due account; subscriptionClient.deleteUserData throws.
     * Expects: returns 0; status PENDING_DELETION; username kept; no local deletes; no audit.
     */
    @Test
    void anonymizeDue_subscriptionFails_keepsTheAccountPending() {
        user.requestDeletion(NOW.minus(Duration.ofDays(15)), "a".repeat(64));
        dueAccounts(List.of(user));
        doThrow(DeletionUnavailableException.class).when(subscriptionClient).deleteUserData(anyString(), anyLong());

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(0, anonymized);
        assertStillPending();
    }

    /**
     * Rule (run 24 review): an account that bought a plan with an old token after the deletion
     * request is not anonymized while that plan renews (it would keep charging nobody).
     * Sends: anonymizeDue(NOW) with a due account; hasRenewingSubscription answers true.
     * Expects: returns 0; still PENDING_DELETION; no internal delete called.
     */
    @Test
    void anonymizeDue_renewingSubscription_waits() {
        user.requestDeletion(NOW.minus(Duration.ofDays(15)), "a".repeat(64));
        dueAccounts(List.of(user));
        when(subscriptionClient.hasRenewingSubscription(SERVICE_TOKEN, USER_ID)).thenReturn(true);

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(0, anonymized);
        assertStillPending();
        verify(catalogClient, never()).deleteUserData(anyString(), anyLong());
        verify(subscriptionClient, never()).deleteUserData(anyString(), anyLong());
    }

    /**
     * Rule (run 24 review): one account failing in an unexpected way (for example a duplicate
     * username on save) does not stop the others.
     * Sends: anonymizeDue(NOW) with two due accounts, 13 first; the token for 13 cannot be made
     * (IllegalStateException); account 12 is fine.
     * Expects: returns 1; account 12 ANONYMIZED.
     */
    @Test
    void anonymizeDue_oneAccountFails_othersContinue() {
        User other = new User("other_user", "other@example.com", PASSWORD_HASH, "US", Role.USER);
        ReflectionTestUtils.setField(other, "id", 13L);
        other.requestDeletion(NOW.minus(Duration.ofDays(20)), "b".repeat(64));
        user.requestDeletion(NOW.minus(Duration.ofDays(15)), "a".repeat(64));
        dueAccounts(List.of(other, user));
        when(tokenService.issueServiceToken(13L)).thenThrow(new IllegalStateException("broken"));

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(1, anonymized);
        assertEquals(AccountStatus.ANONYMIZED, user.getStatus());
        assertEquals(AccountStatus.PENDING_DELETION, other.getStatus());
    }

    /**
     * Rule AC-3 (spec.md contract: only accounts with deletionRequestedAt &lt;= now - 14 days):
     * the repository is asked with exactly that moment, so a younger request is never touched.
     * Sends: anonymizeDue(NOW) with the repository answering no due account.
     * Expects: returns 0; the query used PENDING_DELETION and NOW - 14 days; neither service is
     * asked to delete anything.
     */
    @Test
    void anonymizeDue_asksOnlyForAccountsOlderThanFourteenDays() {
        dueAccounts(List.of());

        int anonymized = accountDeletionService.anonymizeDue(NOW);

        assertEquals(0, anonymized);
        verify(userRepository).findByStatusAndDeletionRequestedAtLessThanEqual(AccountStatus.PENDING_DELETION,
                NOW.minus(Duration.ofDays(RECOVERY_DAYS)));
        verify(catalogClient, never()).deleteUserData(anyString(), anyLong());
        verify(subscriptionClient, never()).deleteUserData(anyString(), anyLong());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param now the moment the service's clock always reports
     * @return a service on the same mocks with a clock fixed at {@code now}
     */
    private AccountDeletionService serviceAt(Instant now) {
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        return new AccountDeletionService(userRepository, profileRepository, refreshTokenRepository,
                dataExportRepository, refreshTokenService, catalogClient, subscriptionClient, tokenService,
                auditService, passwordEncoder, transactionTemplate, fixedClock, RECOVERY_DAYS);
    }

    /** @return the recovery code of a successful deletion request made at NOW */
    private String requestDeletionNow() {
        return accountDeletionService.requestDeletion(USER_ID, ACCESS_TOKEN,
                new DeletionRequest(PASSWORD, USERNAME)).recoveryCode();
    }

    /**
     * Subscription's export answer with one subscription per status.
     *
     * @param statuses the statuses, possibly none
     * @return {"subscriptions":[{"status":...},...],"invoices":[],"sessions":[]}
     */
    private static Map<String, Object> subscriptionsWithStatuses(String... statuses) {
        List<Object> subscriptions = new java.util.ArrayList<>();
        for (String status : statuses) {
            subscriptions.add(Map.of("planName", "Premium", "status", status));
        }
        return Map.of("subscriptions", subscriptions, "invoices", List.of(), "sessions", List.of());
    }

    /**
     * Makes the repository's due-account query (any moment) answer the given accounts.
     *
     * @param accounts the due accounts
     */
    private void dueAccounts(List<User> accounts) {
        when(userRepository.findByStatusAndDeletionRequestedAtLessThanEqual(eq(AccountStatus.PENDING_DELETION),
                any(Instant.class))).thenReturn(accounts);
    }

    /** Checks that the account is still the untouched ACTIVE account. */
    private void assertUnchanged() {
        assertEquals(AccountStatus.ACTIVE, user.getStatus());
        assertNull(user.getDeletionRequestedAt());
        assertNull(user.getRecoveryCodeHash());
        verify(refreshTokenService, never()).revokeAllForUser(any());
    }

    /** Checks that a failed anonymization left the account pending and deleted nothing locally. */
    private void assertStillPending() {
        assertEquals(AccountStatus.PENDING_DELETION, user.getStatus());
        assertEquals(USERNAME, user.getUsername());
        assertEquals("debra@example.com", user.getEmail());
        assertEquals(PASSWORD_HASH, user.getPassword());
        verify(profileRepository, never()).deleteByUserId(any());
        verify(refreshTokenRepository, never()).deleteByUserId(any());
        verify(dataExportRepository, never()).deleteByUserId(any());
        verify(auditService, never()).record(any(), eq("ACCOUNT_ANONYMIZED"), any(), any(), any(), any(), any());
    }

    /**
     * Checks that recovery is refused with 400 "That recovery code is not valid".
     *
     * @param service the service to ask
     * @param request the recovery request
     */
    private static void assertNotValid(AccountDeletionService service, RecoveryRequest request) {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class, () -> service.recover(request));
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals(CODE_NOT_VALID, refused.getMessage());
    }

    /**
     * SHA-256 of a text, as 64 hex characters.
     *
     * @param text the text
     * @return the hex digest
     */
    private static String sha256Hex(String text) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
