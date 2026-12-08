package com.gameflix.subscription;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserDataService}: the internal delete of one account's play sessions and
 * entitlement overrides, called by Auth when an account is anonymized (run 24-account-deletion,
 * spec.md AC-3 and AC-4; idea.md "Done when" 3; docs/SPEC-R2.md section 4.6; REQ-DAT-013 and
 * REQ-DAT-015).
 *
 * <p>The two repositories and the audit service are Mockito mocks. The tests prove that only the
 * given user id is used, that subscriptions and invoices cannot be touched (the service is not
 * even given their repositories), and that one USER_DATA_DELETED audit row records the counts.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class UserDataServiceTest {

    // The account being removed.
    private static final Long USER_ID = 12L;

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private PlaySessionRepository playSessionRepository;

    @Mock
    private EntitlementOverrideRepository overrideRepository;

    @Mock
    private AuditService auditService;

    private UserDataService userDataService;

    /** Builds the real service with the three mocks. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        userDataService = new UserDataService(playSessionRepository, overrideRepository, auditService);
    }

    /**
     * Rule AC-4 (spec.md contract): the delete removes that user's play sessions and overrides by
     * user id only.
     * Sends: deleteUserData(12); the repositories report 4 sessions and 1 override deleted.
     * Expects: deleteByUser(12) on both repositories and no other repository call.
     */
    @Test
    void deleteUserData_deletesOnlyThatUsersSessionsAndOverrides() {
        when(playSessionRepository.deleteByUser(USER_ID)).thenReturn(4);
        when(overrideRepository.deleteByUser(USER_ID)).thenReturn(1);

        userDataService.deleteUserData(USER_ID);

        verify(playSessionRepository).deleteByUser(USER_ID);
        verify(overrideRepository).deleteByUser(USER_ID);
        verifyNoMoreInteractions(playSessionRepository, overrideRepository);
    }

    /**
     * Rule AC-3 (REQ-DAT-015: invoices and subscriptions stay): the service has no
     * SubscriptionRepository or InvoiceRepository at all, so it cannot delete either.
     * Sends: nothing; reads the service's constructor parameters and fields.
     * Expects: no parameter and no field of type SubscriptionRepository or InvoiceRepository.
     */
    @Test
    void service_hasNoSubscriptionOrInvoiceRepository() {
        // Every constructor parameter type.
        for (Constructor<?> constructor : UserDataService.class.getDeclaredConstructors()) {
            for (Class<?> parameterType : constructor.getParameterTypes()) {
                assertNotEquals(SubscriptionRepository.class, parameterType);
                assertNotEquals(InvoiceRepository.class, parameterType);
            }
        }
        // Every field type.
        for (Field field : UserDataService.class.getDeclaredFields()) {
            assertNotEquals(SubscriptionRepository.class, field.getType());
            assertNotEquals(InvoiceRepository.class, field.getType());
        }
    }

    /**
     * Rule AC-4 (spec.md contract: audit USER_DATA_DELETED): one audit row with actor role
     * SERVICE and no user, resource USER / "12", and the two counts in "after".
     * Sends: deleteUserData(12); 4 sessions and 1 override deleted.
     * Expects: record(AuditActor(null, SERVICE), USER_DATA_DELETED, USER, "12", SUCCESS, any,
     * {"sessions": 4, "overrides": 1}).
     */
    @Test
    @SuppressWarnings("unchecked")
    void deleteUserData_auditsTheCounts() {
        when(playSessionRepository.deleteByUser(USER_ID)).thenReturn(4);
        when(overrideRepository.deleteByUser(USER_ID)).thenReturn(1);

        userDataService.deleteUserData(USER_ID);

        // Capture the "after" map to read the two counts.
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq(new AuditActor(null, "SERVICE")), eq("USER_DATA_DELETED"),
                eq("USER"), eq("12"), eq(AuditOutcome.SUCCESS), any(), after.capture());
        assertEquals("4", String.valueOf(after.getValue().get("sessions")));
        assertEquals("1", String.valueOf(after.getValue().get("overrides")));
    }
}
