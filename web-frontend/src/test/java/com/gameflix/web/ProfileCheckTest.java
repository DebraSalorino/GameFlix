package com.gameflix.web;

import com.gameflix.web.dto.ProfileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The reusable "needs a profile" check and the navigation's current profile (run
 * 10-profiles-pages, spec.md AC-4 and AC-5; idea.md "Done when" 4; docs/SPEC-R2.md section 8.4).
 *
 * <p>Where it sits: {@link ServiceErrorHandler} asks {@link ProfileCheck#selectedProfile} for the
 * navigation; a page that needs a profile asks {@link ProfileCheck#hasSelectedProfile} and
 * redirects to {@code /profiles} when it is false. Both read {@code /api/users/me} through a
 * mocked {@link AuthClient}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class ProfileCheckTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");
    private static final ProfileInfo KID = new ProfileInfo(41L, "Kid", "avatar-3");

    // @Mock: a stand-in for the Auth Service client that does only what a test tells it to.
    @Mock
    private AuthClient authClient;

    /**
     * Rule AC-5 (idea.md "Done when" 4): a token with no profile selected fails the check, so the
     * page redirects to /profiles.
     * Sends: hasSelectedProfile("T") where me("T") has selectedProfileId null.
     * Expects: false.
     */
    @Test
    void hasSelectedProfile_isFalse_whenNoneSelected() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));

        assertFalse(new ProfileCheck(authClient).hasSelectedProfile("T"));
    }

    /**
     * Rule AC-5: a token with a profile passes the check.
     * Sends: hasSelectedProfile("T") where me("T") has selectedProfileId 41.
     * Expects: true.
     */
    @Test
    void hasSelectedProfile_isTrue_whenOneIsSelected() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(41L, 2));

        assertTrue(new ProfileCheck(authClient).hasSelectedProfile("T"));
    }

    /**
     * Rule AC-4 (contract): the navigation gets the account's profile whose id is the selected one.
     * Sends: selectedProfile("T") where me says 41 and the list holds Debra (40) and Kid (41).
     * Expects: Kid.
     */
    @Test
    void selectedProfile_returnsTheMatchingProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(41L, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        assertEquals(KID, new ProfileCheck(authClient).selectedProfile("T"));
    }

    /**
     * Rule (contract): nothing selected means no profile in the navigation, and no list call.
     * Sends: selectedProfile("T") where me says selectedProfileId null.
     * Expects: null; listProfiles never called.
     */
    @Test
    void selectedProfile_isNull_whenNoneSelected() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));

        assertNull(new ProfileCheck(authClient).selectedProfile("T"));
        verify(authClient, never()).listProfiles(any(), any());
    }

    /**
     * Rule (contract): a selected id that is not in the list gives no profile.
     * Sends: selectedProfile("T") where me says 99 and the list holds Debra and Kid.
     * Expects: null.
     */
    @Test
    void selectedProfile_isNull_whenIdIsNotInTheList() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(99L, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        assertNull(new ProfileCheck(authClient).selectedProfile("T"));
    }

    /**
     * EDGE CASE. Rule (contract): the navigation never breaks a page; Auth being down gives no
     * profile instead of an error.
     * Sends: selectedProfile("T") while me("T") throws ResourceAccessException.
     * Expects: null, no exception.
     */
    @Test
    void selectedProfile_isNull_whenAuthIsDown() {
        when(authClient.me("T")).thenThrow(new ResourceAccessException("down"));

        assertNull(new ProfileCheck(authClient).selectedProfile("T"));
    }

    /**
     * Rule (contract): a visitor who is not signed in has no profile, and Auth is not asked.
     * Sends: selectedProfile(null).
     * Expects: null; AuthClient never called.
     */
    @Test
    void selectedProfile_isNull_forNullToken_withoutCallingAuth() {
        assertNull(new ProfileCheck(authClient).selectedProfile(null));
        verifyNoInteractions(authClient);
    }

    // ------------------------------------------------------------------ run 20: isAdmin

    /**
     * Rule (run 20-admin-catalog spec.md contract; SPEC-R2 8.3): an account whose role is ADMIN
     * is an administrator, so the navigation shows "Admin".
     * Sends: isAdmin("T") where me("T") has role ADMIN.
     * Expects: true.
     */
    @Test
    void isAdmin_isTrue_forAdminRole() {
        when(authClient.me("T")).thenReturn(new com.gameflix.web.dto.UserProfile(1L, "admin",
                "admin@gameflix.test", "ADMIN", "US", false, null, 0));

        assertTrue(new ProfileCheck(authClient).isAdmin("T"));
    }

    /**
     * Rule (run 20 contract): an ordinary user is not an administrator.
     * Sends: isAdmin("T") where me("T") has role USER.
     * Expects: false.
     */
    @Test
    void isAdmin_isFalse_forUserRole() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));

        assertFalse(new ProfileCheck(authClient).isAdmin("T"));
    }

    /**
     * Rule (run 20 contract): a visitor who is not signed in is not an administrator, and Auth is
     * not asked.
     * Sends: isAdmin(null).
     * Expects: false; AuthClient never called.
     */
    @Test
    void isAdmin_isFalse_forNullToken_withoutCallingAuth() {
        assertFalse(new ProfileCheck(authClient).isAdmin(null));
        verifyNoInteractions(authClient);
    }

    /**
     * Rule (run 20 contract): the navigation must never break a page; Auth being down means "not
     * an administrator".
     * Sends: isAdmin("T") where me("T") throws ResourceAccessException.
     * Expects: false.
     */
    @Test
    void isAdmin_isFalse_whenAuthIsDown() {
        when(authClient.me("T")).thenThrow(new ResourceAccessException("down"));

        assertFalse(new ProfileCheck(authClient).isAdmin("T"));
    }
}
