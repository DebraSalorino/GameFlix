package com.gameflix.auth;

import com.gameflix.auth.dto.AdminAccountResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AdminAccountService}: searching accounts, reading one, changing its
 * region and unlocking it (run 21-admin-accounts, spec.md AC-1; idea.md "Done when" 2 and 5;
 * docs/SPEC-R2.md section 4.7; REQ-ADM-004 to 006).
 *
 * <p>Where it sits: no Spring and no database. {@link UserRepository}, {@link ProfileRepository}
 * and {@link AuditService} are Mockito mocks; the clock is fixed at {@link #NOW}, so "is this
 * account locked?" always has the same answer.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
// @MockitoSettings(LENIENT): setUp gives every account a profile count that a test refused early
// never asks for; lenient means an unused answer is not an error.
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminAccountServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The administrator making every change, and the actor the audit rows must name.
    private static final Long ADMIN_ID = 1L;
    private static final AuditActor ADMIN_ACTOR = new AuditActor(1L, "ADMIN");

    // The account the administrator works on, as in idea.md.
    private static final Long USER_ID = 12L;

    // A lock that is still running at NOW, and one that ended an hour before NOW.
    private static final Instant LOCKED_UNTIL = NOW.plus(Duration.ofMinutes(15));
    private static final Instant LOCK_ENDED = NOW.minus(Duration.ofHours(1));

    // When the example accounts were created.
    private static final Instant CREATED_AT = Instant.parse("2026-09-01T10:00:00Z");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private UserRepository userRepository;

    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private AuditService auditService;

    private AdminAccountService adminAccountService;

    /**
     * Builds the service with the mocks and a clock that always says {@link #NOW}. Every account
     * has one profile unless a test says otherwise.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        adminAccountService = new AdminAccountService(userRepository, profileRepository, auditService, fixedClock);
        when(profileRepository.countByUserId(any())).thenReturn(1L);
    }

    // ------------------------------------------------------------------ search

    /**
     * Rule AC-1 (idea.md "Behavior" 1): the query is trimmed before searching username and email.
     * Sends: search("  de  ").
     * Expects: findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc("de", "de") is asked.
     */
    @Test
    void search_trimsTheQuery() {
        when(userRepository.findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc("de", "de"))
                .thenReturn(List.of());

        adminAccountService.search("  de  ");

        verify(userRepository).findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc("de", "de");
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1): a query of one character is refused.
     * Sends: search("d").
     * Expects: RequestRefusedException 400 "Enter at least 2 characters"; the repository is not asked.
     */
    @Test
    void search_oneCharacter_is400() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.search("d"));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("Enter at least 2 characters", refused.getMessage());
        verify(userRepository, never()).findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc(anyString(),
                anyString());
    }

    /**
     * Rule AC-1 (spec.md contract): spaces do not count, so " d " is one character after trimming.
     * Sends: search(" d ").
     * Expects: RequestRefusedException 400 "Enter at least 2 characters".
     */
    @Test
    void search_oneCharacterAfterTrimming_is400() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.search(" d "));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("Enter at least 2 characters", refused.getMessage());
    }

    /**
     * Rule (spec.md contract): no query at all is refused like a short one.
     * Sends: search(null).
     * Expects: RequestRefusedException 400 "Enter at least 2 characters".
     */
    @Test
    void search_null_is400() {
        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.search(null));

        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        assertEquals("Enter at least 2 characters", refused.getMessage());
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1): each result carries every field, the profile count from
     * ProfileRepository.countByUserId, and status LOCKED while the lock runs, else ACTIVE.
     * Sends: search("deb") where the repository finds debra_s (12, locked until NOW + 15 min,
     * 2 profiles) and deb_old (13, a lock that ended an hour ago, 1 profile).
     * Expects: two results in that order; debra_s has every field and status LOCKED with
     * lockedUntil NOW + 15 min and profileCount 2; deb_old has status ACTIVE.
     */
    @Test
    void search_returnsEveryField_lockedAndActive() {
        User locked = user(USER_ID, "debra_s", "debra@example.test", "US");
        locked.lockUntil(LOCKED_UNTIL);
        User unlocked = user(13L, "deb_old", "old@example.test", "EU");
        unlocked.lockUntil(LOCK_ENDED);
        when(userRepository.findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc("deb", "deb"))
                .thenReturn(List.of(locked, unlocked));
        when(profileRepository.countByUserId(USER_ID)).thenReturn(2L);
        when(profileRepository.countByUserId(13L)).thenReturn(1L);

        List<AdminAccountResponse> results = adminAccountService.search("deb");

        assertEquals(2, results.size());
        AdminAccountResponse first = results.get(0);
        assertEquals(USER_ID, first.userId());
        assertEquals("debra_s", first.username());
        assertEquals("debra@example.test", first.email());
        assertEquals("US", first.region());
        assertEquals("USER", first.role());
        assertEquals("LOCKED", first.status());
        assertEquals(2L, first.profileCount());
        assertEquals(LOCKED_UNTIL, first.lockedUntil());
        assertEquals(CREATED_AT, first.createdAt());

        AdminAccountResponse second = results.get(1);
        assertEquals(13L, second.userId());
        assertEquals("ACTIVE", second.status(), "a lock that has ended is ACTIVE");
        assertEquals(1L, second.profileCount());
    }

    /**
     * Rule (spec.md contract): an account that was never locked is ACTIVE.
     * Sends: search("debra") finding debra_s with no lockedUntil.
     * Expects: status ACTIVE; lockedUntil null.
     */
    @Test
    void search_neverLocked_isActive() {
        User account = user(USER_ID, "debra_s", "debra@example.test", "US");
        when(userRepository.findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc("debra", "debra"))
                .thenReturn(List.of(account));

        List<AdminAccountResponse> results = adminAccountService.search("debra");

        assertEquals("ACTIVE", results.get(0).status());
        assertNull(results.get(0).lockedUntil());
    }

    // ------------------------------------------------------------------ get one

    /**
     * Rule AC-1 (idea.md "Behavior" 1): one account by id.
     * Sends: getAccount(12) for a stored debra_s.
     * Expects: userId 12, username debra_s, status ACTIVE.
     */
    @Test
    void getAccount_returnsTheAccount() {
        storedUser("US");

        AdminAccountResponse account = adminAccountService.getAccount(USER_ID);

        assertEquals(USER_ID, account.userId());
        assertEquals("debra_s", account.username());
        assertEquals("ACTIVE", account.status());
    }

    /**
     * Rule AC-1 (spec.md contract): an unknown id is 404.
     * Sends: getAccount(99) where findById(99) is empty.
     * Expects: RequestRefusedException 404 "Account not found".
     */
    @Test
    void getAccount_unknown_is404() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.getAccount(99L));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("Account not found", refused.getMessage());
    }

    // ------------------------------------------------------------------ region

    /**
     * Rule AC-1 (idea.md "Behavior" 2; SPEC-R2 4.7): the region changes and the change is audited
     * with the old and the new value.
     * Sends: changeRegion(admin 1, user 12, "UK") on an account in US.
     * Expects: the user's region is UK; the answer says UK; one audit row
     * ACCOUNT_REGION_CHANGED, resource USER "12", before {"region":"US"}, after {"region":"UK"}.
     */
    @Test
    void changeRegion_changesAndAudits() {
        User account = storedUser("US");

        AdminAccountResponse result = adminAccountService.changeRegion(ADMIN_ID, USER_ID, "UK");

        assertEquals("UK", account.getRegion());
        assertEquals("UK", result.region());
        AuditCall audit = onlyAudit("USER", "12");
        assertEquals("ACCOUNT_REGION_CHANGED", audit.action);
        assertEquals("US", String.valueOf(audit.before.get("region")));
        assertEquals("UK", String.valueOf(audit.after.get("region")));
    }

    /**
     * Rule (spec.md contract): choosing the region the account already has changes nothing and
     * writes no audit row.
     * Sends: changeRegion(admin 1, user 12, "US") on an account in US.
     * Expects: region still US; the answer says US; auditService.record never called.
     */
    @Test
    void changeRegion_sameRegion_writesNoAudit() {
        User account = storedUser("US");

        AdminAccountResponse result = adminAccountService.changeRegion(ADMIN_ID, USER_ID, "US");

        assertEquals("US", account.getRegion());
        assertEquals("US", result.region());
        verifyNoAudit();
    }

    /**
     * Rule (spec.md contract): changing an unknown account is 404, with no audit row.
     * Sends: changeRegion(admin 1, user 99, "UK") where findById(99) is empty.
     * Expects: RequestRefusedException 404 "Account not found"; no audit.
     */
    @Test
    void changeRegion_unknown_is404() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.changeRegion(ADMIN_ID, 99L, "UK"));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("Account not found", refused.getMessage());
        verifyNoAudit();
    }

    // ------------------------------------------------------------------ unlock

    /**
     * Rule AC-1 (idea.md "Behavior" 3): unlocking clears the lock, the failure count and the
     * failure window, so the account can sign in again at once; the change is audited.
     * Sends: unlock(admin 1, user 12) on an account locked until NOW + 15 min with 3 recent failures.
     * Expects: lockedUntil null, failedLoginCount 0, failedLoginWindowStart null; one audit row
     * ACCOUNT_UNLOCKED, resource USER "12", before lockedUntil = the lock as text and
     * failedLoginCount 3, after lockedUntil null and failedLoginCount 0.
     */
    @Test
    void unlock_clearsLockAndCount_andAudits() {
        User account = storedUser("US");
        account.lockUntil(LOCKED_UNTIL);
        account.recordFailedLogin(NOW.minus(Duration.ofMinutes(2)), 3);

        adminAccountService.unlock(ADMIN_ID, USER_ID);

        assertNull(account.getLockedUntil());
        assertEquals(0, account.getFailedLoginCount());
        assertNull(account.getFailedLoginWindowStart());

        AuditCall audit = onlyAudit("USER", "12");
        assertEquals("ACCOUNT_UNLOCKED", audit.action);
        assertEquals(LOCKED_UNTIL.toString(), String.valueOf(audit.before.get("lockedUntil")));
        assertEquals("3", String.valueOf(audit.before.get("failedLoginCount")));
        assertTrue(audit.after.containsKey("lockedUntil"), "after names lockedUntil");
        assertNull(audit.after.get("lockedUntil"));
        assertEquals("0", String.valueOf(audit.after.get("failedLoginCount")));
    }

    /**
     * Rule (run 21 review, as for the region): unlocking an account with no lock and no failed
     * sign-ins changes nothing and writes no audit row.
     * Sends: unlock(admin, 12) for an account never locked, failure count 0.
     * Expects: no save; no audit.
     */
    @Test
    void unlock_nothingToClear_changesNothing() {
        storedUser("US");

        adminAccountService.unlock(ADMIN_ID, USER_ID);

        verify(userRepository, never()).save(any(User.class));
        verifyNoAudit();
    }

    /**
     * Rule (spec.md contract): unlocking an unknown account is 404, with no audit row.
     * Sends: unlock(admin 1, user 99) where findById(99) is empty.
     * Expects: RequestRefusedException 404 "Account not found"; no audit.
     */
    @Test
    void unlock_unknown_is404() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> adminAccountService.unlock(ADMIN_ID, 99L));

        assertEquals(HttpStatus.NOT_FOUND, refused.getStatus());
        assertEquals("Account not found", refused.getMessage());
        verifyNoAudit();
    }

    /**
     * Rule (User contract): User.unlock() alone clears the lock, the count and the window.
     * Sends: unlock() on a user locked until NOW + 15 min with 4 recent failures.
     * Expects: lockedUntil null, failedLoginCount 0, failedLoginWindowStart null.
     */
    @Test
    void userUnlock_clearsEverything() {
        User account = user(USER_ID, "debra_s", "debra@example.test", "US");
        account.lockUntil(LOCKED_UNTIL);
        account.recordFailedLogin(NOW, 4);

        account.unlock();

        assertNull(account.getLockedUntil());
        assertEquals(0, account.getFailedLoginCount());
        assertNull(account.getFailedLoginWindowStart());
    }

    // ------------------------------------------------------------------ helpers

    /** One captured call to auditService.record. */
    private record AuditCall(String action, Map<String, Object> before, Map<String, Object> after) {
    }

    /**
     * Checks that auditService.record was called exactly once, by the administrator, with a
     * SUCCESS outcome and the given resource, and returns what it was given.
     *
     * @param resourceType the expected resource type
     * @param resourceId   the expected resource id
     * @return the action and the before and after maps of that one call
     */
    private AuditCall onlyAudit(String resourceType, String resourceId) {
        ArgumentCaptor<String> action = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService, times(1)).record(eq(ADMIN_ACTOR), action.capture(), eq(resourceType), eq(resourceId),
                eq(AuditOutcome.SUCCESS), before.capture(), after.capture());
        assertNotNull(before.getValue(), "before values are recorded");
        assertNotNull(after.getValue(), "after values are recorded");
        return new AuditCall(action.getValue(), before.getValue(), after.getValue());
    }

    /** Checks that no audit row was written. */
    private void verifyNoAudit() {
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /**
     * Builds a USER account with the given id and created-at time {@link #CREATED_AT}, as the
     * database would return it (id and createdAt are set by JPA, so the test sets them directly).
     */
    private static User user(Long id, String username, String email, String region) {
        User account = new User(username, email, "{bcrypt}hash", region, Role.USER);
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "createdAt", CREATED_AT);
        return account;
    }

    /**
     * Puts debra_s (id 12) with the given region into the fake database.
     *
     * @return the stored user
     */
    private User storedUser(String region) {
        User account = user(USER_ID, "debra_s", "debra@example.test", region);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(account));
        return account;
    }
}
