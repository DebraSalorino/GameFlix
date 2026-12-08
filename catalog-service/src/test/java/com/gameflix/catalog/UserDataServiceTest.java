package com.gameflix.catalog;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserDataService}: the internal delete of one account's favorites and play
 * history, called by Auth when an account is anonymized (run 24-account-deletion, spec.md AC-4;
 * idea.md "Done when" 3; docs/SPEC-R2.md section 4.6; REQ-DAT-013).
 *
 * <p>The two repositories and the audit service are Mockito mocks. The tests prove that only the
 * given user id is used and that one USER_DATA_DELETED audit row records the two counts.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class UserDataServiceTest {

    // The account being removed.
    private static final Long USER_ID = 12L;

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private FavoriteRepository favoriteRepository;

    @Mock
    private PlayHistoryRepository playHistoryRepository;

    @Mock
    private AuditService auditService;

    private UserDataService userDataService;

    /** Builds the real service with the three mocks. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        userDataService = new UserDataService(favoriteRepository, playHistoryRepository, auditService);
    }

    /**
     * Rule AC-4 (spec.md contract): the delete removes that user's favorites and play history by
     * user id only, and touches nothing else in the repositories.
     * Sends: deleteUserData(12); the repositories report 3 favorites and 5 play rows deleted.
     * Expects: deleteByUser(12) on both repositories and no other repository call.
     */
    @Test
    void deleteUserData_deletesOnlyThatUsersRows() {
        when(favoriteRepository.deleteByUser(USER_ID)).thenReturn(3);
        when(playHistoryRepository.deleteByUser(USER_ID)).thenReturn(5);

        userDataService.deleteUserData(USER_ID);

        verify(favoriteRepository).deleteByUser(USER_ID);
        verify(playHistoryRepository).deleteByUser(USER_ID);
        verifyNoMoreInteractions(favoriteRepository, playHistoryRepository);
    }

    /**
     * Rule AC-4 (spec.md contract: audit USER_DATA_DELETED): one audit row with actor role
     * SERVICE and no user, resource USER / "12", and the two counts in "after".
     * Sends: deleteUserData(12); 3 favorites and 5 play rows deleted.
     * Expects: record(AuditActor(null, SERVICE), USER_DATA_DELETED, USER, "12", SUCCESS, null,
     * {"favorites": 3, "playHistory": 5}).
     */
    @Test
    @SuppressWarnings("unchecked")
    void deleteUserData_auditsTheCounts() {
        when(favoriteRepository.deleteByUser(USER_ID)).thenReturn(3);
        when(playHistoryRepository.deleteByUser(USER_ID)).thenReturn(5);

        userDataService.deleteUserData(USER_ID);

        // Capture the "after" map to read the two counts.
        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq(new AuditActor(null, "SERVICE")), eq("USER_DATA_DELETED"),
                eq("USER"), eq("12"), eq(AuditOutcome.SUCCESS), any(), after.capture());
        assertEquals("3", String.valueOf(after.getValue().get("favorites")));
        assertEquals("5", String.valueOf(after.getValue().get("playHistory")));
    }

    /**
     * Rule AC-4: an account with nothing stored still succeeds and is audited with zero counts.
     * Sends: deleteUserData(12); both repositories delete 0 rows.
     * Expects: one USER_DATA_DELETED audit row with favorites 0 and playHistory 0.
     */
    @Test
    @SuppressWarnings("unchecked")
    void deleteUserData_nothingStored_auditsZeroCounts() {
        when(favoriteRepository.deleteByUser(USER_ID)).thenReturn(0);
        when(playHistoryRepository.deleteByUser(USER_ID)).thenReturn(0);

        userDataService.deleteUserData(USER_ID);

        ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq(new AuditActor(null, "SERVICE")), eq("USER_DATA_DELETED"),
                eq("USER"), eq("12"), eq(AuditOutcome.SUCCESS), any(), after.capture());
        assertEquals("0", String.valueOf(after.getValue().get("favorites")));
        assertEquals("0", String.valueOf(after.getValue().get("playHistory")));
    }
}
