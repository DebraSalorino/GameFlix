package com.gameflix.web;

import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.UserProfile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Answers "which profile is playing?" for the pages.
 *
 * <p>Where it sits: {@link ServiceErrorHandler} asks {@link #selectedProfile} for the navigation
 * bar of every page; a page that needs a profile (play, favorites, history in later runs) calls
 * {@link #hasSelectedProfile} and redirects to {@code /profiles} when it is false.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 8.2 (navigation shows the profile) and 8.4 (pages that
 * need a profile redirect to {@code /profiles}).
 */
// @Component: Spring creates one shared instance and injects it where needed.
@Component
public class ProfileCheck {

    private final AuthClient authClient;

    /** @param authClient asks the Auth Service for the account and its profiles */
    public ProfileCheck(AuthClient authClient) {
        this.authClient = authClient;
    }

    /**
     * The selected profile, for the navigation bar.
     *
     * @param token the access token, or null when signed out
     * @return the profile, or null when none is selected or the Auth Service cannot answer
     */
    public ProfileInfo selectedProfile(String token) {
        if (token == null) {
            return null;
        }
        try {
            UserProfile me = authClient.me(token);
            if (me == null || me.selectedProfileId() == null) {
                return null;
            }
            for (ProfileInfo profile : authClient.listProfiles(token, me.id())) {
                if (me.selectedProfileId().equals(profile.profileId())) {
                    return profile;
                }
            }
            // The selected profile was deleted meanwhile: show none.
            return null;
        } catch (RestClientException authProblem) {
            // The navigation bar must never break a page; the page's own calls report real errors.
            return null;
        }
    }

    /**
     * Whether the signed-in user is an administrator, for the navigation's "Admin" link
     * (docs/SPEC-R2.md section 8.3). The services enforce the role regardless.
     *
     * @param token the access token, or null when signed out
     * @return true for role ADMIN; false otherwise or when Auth cannot answer
     */
    public boolean isAdmin(String token) {
        if (token == null) {
            return false;
        }
        try {
            UserProfile me = authClient.me(token);
            return me != null && "ADMIN".equals(me.role());
        } catch (RestClientException authProblem) {
            // The navigation must never break a page.
            return false;
        }
    }

    /**
     * The reusable "needs a profile" check (SPEC-R2 8.4).
     *
     * @param token the access token
     * @return true when the token carries a selected profile
     */
    public boolean hasSelectedProfile(String token) {
        UserProfile me = authClient.me(token);
        return me != null && me.selectedProfileId() != null;
    }
}
