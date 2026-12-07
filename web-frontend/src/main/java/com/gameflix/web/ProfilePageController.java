package com.gameflix.web;

import com.gameflix.web.dto.ApiError;
import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.SelectedProfileToken;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;
import java.util.Map;

/**
 * The profile pages: the "Who's playing?" picker ({@code /profiles}) and profile management
 * ({@code /account/profiles}: create, rename, change avatar, delete with a confirmation step).
 *
 * <p>Where it sits: browser → <b>ProfilePageController</b> → {@link AuthClient} → Auth Service
 * profile endpoints. Every page needs the sign-in cookie; without it the user goes to
 * {@code /login}. A 401 from Auth goes to {@link ServiceErrorHandler} (session expired).
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.2 (rows "{@code GET /profiles}" and
 * "{@code GET /account/profiles}"; REQ-ACC-032 to 037).
 */
// @Controller: the methods return template names (or "redirect:...").
@Controller
public class ProfilePageController {

    // The eight preset avatars (docs/SPEC-R2.md section 4.4); fragments.html gives each a colour.
    private static final List<String> AVATARS = List.of(
            "avatar-1", "avatar-2", "avatar-3", "avatar-4", "avatar-5", "avatar-6", "avatar-7", "avatar-8");

    // What a screen reader says for each avatar: its colour (run 10 review), matching fragments.html.
    private static final Map<String, String> AVATAR_NAMES = Map.of(
            "avatar-1", "Blue", "avatar-2", "Green", "avatar-3", "Red", "avatar-4", "Purple",
            "avatar-5", "Orange", "avatar-6", "Teal", "avatar-7", "Pink", "avatar-8", "Grey");

    private final AuthClient authClient;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient  calls the Auth Service
     * @param tokenCookie reads the sign-in cookies and writes the new access token
     */
    public ProfilePageController(AuthClient authClient, TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * "Who's playing?": one button per profile.
     *
     * @return the {@code profiles} template, or a redirect to {@code /login}
     */
    // @GetMapping: handles GET for this path.
    @GetMapping("/profiles")
    public String profiles(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        model.addAttribute("profiles", authClient.listProfiles(token, accountId(token)));
        return "profiles";
    }

    /**
     * Selects a profile: Auth stores it on the refresh token and returns a new access token with
     * {@code profileId}, which replaces the access cookie.
     *
     * @return a redirect to the catalog, or to {@code /login} without both cookies
     */
    // @PostMapping: handles POST. @PathVariable: takes {profileId} from the URL.
    @PostMapping("/profiles/{profileId}/select")
    public String selectProfile(@PathVariable Long profileId, HttpServletRequest request,
                                HttpServletResponse response) {
        String token = tokenCookie.read(request);
        String refreshToken = tokenCookie.readRefresh(request);
        // The choice is remembered on the refresh token, so both cookies are needed.
        if (token == null || refreshToken == null) {
            return "redirect:/login";
        }
        SelectedProfileToken selected = authClient.selectProfile(token, accountId(token), profileId, refreshToken);
        // SECURITY: the new token goes straight into the HttpOnly cookie, never onto a page.
        tokenCookie.writeAccess(response, selected.token());
        return "redirect:/";
    }

    /**
     * The management page: every profile with a rename/avatar form, and a create form.
     *
     * @return the {@code account-profiles} template, or a redirect to {@code /login}
     */
    @GetMapping("/account/profiles")
    public String accountProfiles(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        addManagementModel(token, accountId(token), model);
        return "account-profiles";
    }

    /**
     * Creates a profile.
     *
     * @param name     the name typed in the form
     * @param avatarId the chosen avatar
     * @return a redirect back with "created", or the page again with the service's message
     */
    // @RequestParam: takes a form field by its name.
    @PostMapping("/account/profiles")
    public String createProfile(@RequestParam String name, @RequestParam(required = false) String avatarId,
                                HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Long accountId = accountId(token);
        try {
            authClient.createProfile(token, accountId, name, avatarId);
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict refused) {
            // A bad name or avatar (400) or a sixth profile (409): show Auth's message at the form,
            // keeping what was typed.
            model.addAttribute("createError", serviceMessage(refused));
            model.addAttribute("name", name);
            model.addAttribute("avatarId", avatarId);
            addManagementModel(token, accountId, model);
            return "account-profiles";
        }
        return "redirect:/account/profiles?created";
    }

    /**
     * Renames a profile and sets its avatar.
     *
     * @param profileId the profile
     * @param name      the new name
     * @param avatarId  the new avatar
     * @return a redirect back with "saved", or the page again with the message at that profile
     */
    @PostMapping("/account/profiles/{profileId}")
    public String updateProfile(@PathVariable Long profileId, @RequestParam String name,
                                @RequestParam(required = false) String avatarId,
                                HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Long accountId = accountId(token);
        try {
            authClient.updateProfile(token, accountId, profileId, name, avatarId);
        } catch (HttpClientErrorException.BadRequest refused) {
            // Show the message at that profile's form, with what was typed (run 10 review).
            model.addAttribute("editError", serviceMessage(refused));
            model.addAttribute("editProfileId", profileId);
            model.addAttribute("editName", name);
            model.addAttribute("editAvatarId", avatarId);
            addManagementModel(token, accountId, model);
            return "account-profiles";
        } catch (HttpClientErrorException.NotFound gone) {
            // Deleted meanwhile (or not this account's): there is no form to show it at.
            return "redirect:/account/profiles?notFound";
        }
        return "redirect:/account/profiles?saved";
    }

    /**
     * The confirmation step before deleting, naming what is deleted.
     *
     * @param profileId the profile
     * @return the {@code profile-delete} template, or back to the list when it is not this account's
     */
    @GetMapping("/account/profiles/{profileId}/delete")
    public String deleteConfirmation(@PathVariable Long profileId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // Find the profile in the account's own list, so only its own profiles can be shown.
        for (ProfileInfo profile : authClient.listProfiles(token, accountId(token))) {
            if (profile.profileId().equals(profileId)) {
                model.addAttribute("profile", profile);
                return "profile-delete";
            }
        }
        return "redirect:/account/profiles";
    }

    /**
     * Deletes a profile after the confirmation.
     *
     * @param profileId the profile
     * @return a redirect back with "deleted", or the page again with "You cannot delete your last profile"
     */
    @PostMapping("/account/profiles/{profileId}/delete")
    public String deleteProfile(@PathVariable Long profileId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        UserProfile me = currentAccount(token);
        Long accountId = me.id();
        try {
            authClient.deleteProfile(token, accountId, profileId);
        } catch (HttpClientErrorException.Conflict lastProfile) {
            model.addAttribute("deleteError", serviceMessage(lastProfile));
            addManagementModel(token, accountId, model);
            return "account-profiles";
        }
        // The profile in use was deleted: the access token still names it, so choose again now
        // (run 10 review).
        if (profileId.equals(me.selectedProfileId())) {
            return "redirect:/profiles";
        }
        return "redirect:/account/profiles?deleted";
    }

    /**
     * The signed-in user's account id, from {@code GET /api/users/me} (the frontend never decodes
     * tokens itself).
     *
     * @param token the access token
     * @return the account id
     */
    private Long accountId(String token) {
        return currentAccount(token).id();
    }

    /**
     * The signed-in user's account, from {@code GET /api/users/me}.
     *
     * @param token the access token
     * @return the account (never null)
     */
    private UserProfile currentAccount(String token) {
        UserProfile me = authClient.me(token);
        // No body means the account is gone: treat it like an expired sign-in.
        if (me == null) {
            throw HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "No account", null, null, null);
        }
        return me;
    }

    /**
     * Puts the profiles and the avatar choices into the model.
     *
     * @param token     the access token
     * @param accountId the account
     * @param model     the page's data
     */
    private void addManagementModel(String token, Long accountId, Model model) {
        model.addAttribute("profiles", authClient.listProfiles(token, accountId));
        model.addAttribute("avatars", AVATARS);
        model.addAttribute("avatarNames", AVATAR_NAMES);
    }

    /**
     * Auth's own message from an error body, for example "An account can have up to five profiles".
     *
     * @param refused the 4xx from Auth
     * @return the message, or a general one when the body has none
     */
    private String serviceMessage(HttpClientErrorException refused) {
        ApiError error = refused.getResponseBodyAs(ApiError.class);
        if (error != null && error.message() != null) {
            return error.message();
        }
        return "That did not work. Please check the form and try again.";
    }
}
