package com.gameflix.catalog;

import com.gameflix.catalog.dto.CatalogExportResponse;
import com.gameflix.catalog.dto.ExportFavorite;
import com.gameflix.catalog.dto.ExportPlay;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CatalogExportService}: the caller's favorites and play history for the
 * data export (run 23-data-export, spec.md AC-1; idea.md "Done when" 4; docs/SPEC-R2.md section
 * 4.6; REQ-DAT-001).
 *
 * <p>The two repositories are Mockito mocks. The tests prove that the service asks them only for
 * the caller's own user id, returns the rows of every profile, and copies each field across.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class CatalogExportServiceTest {

    // The account and its two profiles.
    private static final Long USER_ID = 7L;
    private static final Long PROFILE_A = 40L;
    private static final Long PROFILE_B = 41L;

    private static final Instant T1 = Instant.parse("2026-11-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-11-02T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-11-03T10:00:00Z");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private FavoriteRepository favoriteRepository;

    @Mock
    private PlayHistoryRepository playHistoryRepository;

    private CatalogExportService catalogExportService;

    /** Builds the real service with the two mocks. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        catalogExportService = new CatalogExportService(favoriteRepository, playHistoryRepository);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1): the export holds the favorites and play history of every
     * profile of the caller, and asks the repositories only by the caller's user id.
     * Sends: exportFor(user 7, profile 40 selected); the repositories hold one favorite and one
     * play row for profile 40 and one of each for profile 41.
     * Expects: two favorites and two play rows (both profiles), fields copied; the repositories
     * were asked only findBy...(7) and nothing else.
     */
    @Test
    void exportFor_returnsEveryProfileOfTheCaller() {
        Favorite favoriteA = new Favorite(PROFILE_A, 3L, USER_ID, T2);
        Favorite favoriteB = new Favorite(PROFILE_B, 5L, USER_ID, T1);
        PlayHistory playA = new PlayHistory(PROFILE_A, 3L, USER_ID, T1);
        playA.recordPlay(T3);
        PlayHistory playB = new PlayHistory(PROFILE_B, 9L, USER_ID, T2);
        when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(USER_ID)).thenReturn(List.of(favoriteA, favoriteB));
        when(playHistoryRepository.findByUserIdOrderByLastPlayedAtDesc(USER_ID)).thenReturn(List.of(playA, playB));

        CatalogExportResponse export = catalogExportService.exportFor(new CurrentUser(USER_ID, "USER", "US", PROFILE_A));

        assertEquals(2, export.favorites().size());
        assertEquals(new ExportFavorite(PROFILE_A, 3L, T2), export.favorites().get(0));
        assertEquals(new ExportFavorite(PROFILE_B, 5L, T1), export.favorites().get(1));

        assertEquals(2, export.playHistory().size());
        assertEquals(new ExportPlay(PROFILE_A, 3L, T1, T3, 2), export.playHistory().get(0));
        assertEquals(new ExportPlay(PROFILE_B, 9L, T2, T2, 1), export.playHistory().get(1));

        // Only the caller's id is ever used: no per-profile query, no other account.
        verify(favoriteRepository).findByUserIdOrderByCreatedAtDesc(USER_ID);
        verify(playHistoryRepository).findByUserIdOrderByLastPlayedAtDesc(USER_ID);
        verifyNoMoreInteractions(favoriteRepository, playHistoryRepository);
    }

    /**
     * Rule AC-1 (spec.md contract: no profile needs to be selected): a caller with no profile
     * selected still gets the rows of every profile.
     * Sends: exportFor(user 7, no profile); one favorite of profile 41 and one play row of
     * profile 40.
     * Expects: both rows in the answer, no exception.
     */
    @Test
    void exportFor_withoutSelectedProfile_returnsEverything() {
        when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(USER_ID))
                .thenReturn(List.of(new Favorite(PROFILE_B, 5L, USER_ID, T1)));
        when(playHistoryRepository.findByUserIdOrderByLastPlayedAtDesc(USER_ID))
                .thenReturn(List.of(new PlayHistory(PROFILE_A, 3L, USER_ID, T2)));

        CatalogExportResponse export = catalogExportService.exportFor(new CurrentUser(USER_ID, "USER", "US", null));

        assertEquals(List.of(new ExportFavorite(PROFILE_B, 5L, T1)), export.favorites());
        assertEquals(List.of(new ExportPlay(PROFILE_A, 3L, T2, T2, 1)), export.playHistory());
    }

    /**
     * Rule AC-1: an account with no favorites and no history gets two empty lists, never null.
     * Sends: exportFor(user 7); both repositories return empty lists.
     * Expects: favorites and playHistory are empty lists.
     */
    @Test
    void exportFor_nothingStored_returnsEmptyLists() {
        when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(USER_ID)).thenReturn(List.of());
        when(playHistoryRepository.findByUserIdOrderByLastPlayedAtDesc(USER_ID)).thenReturn(List.of());

        CatalogExportResponse export = catalogExportService.exportFor(new CurrentUser(USER_ID, "USER", "US", null));

        assertEquals(List.of(), export.favorites());
        assertEquals(List.of(), export.playHistory());
    }
}
