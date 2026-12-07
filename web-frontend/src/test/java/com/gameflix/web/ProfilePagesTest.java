package com.gameflix.web;

import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.SelectedProfileToken;
import com.gameflix.web.dto.TokenResult;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The profile pages for run 10-profiles-pages (spec.md AC-1, AC-2, AC-3; idea.md "Done when" 2
 * and 3; docs/SPEC-R2.md section 8.2): where login lands, the "Who's playing?" picker and its
 * select POST, and the /account/profiles management forms with their error messages.
 *
 * <p>Where it sits: the browser posts to {@link AccountPageController} (login) and
 * {@link ProfilePageController} (everything else), which call the Auth Service through
 * {@link AuthClient}. Here the controller methods are called directly with a mocked AuthClient
 * and a real {@link TokenCookie}, so the Set-Cookie headers are the ones a browser would get.
 * No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class ProfilePagesTest {

    /** The account id /api/users/me returns in these tests. */
    private static final Long ACCOUNT_ID = 12L;

    /** The id of the "Kid" profile. */
    private static final Long KID_ID = 41L;

    /** The refresh cookie's value in these tests. */
    private static final String REFRESH = "the-refresh-value";

    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");
    private static final ProfileInfo KID = new ProfileInfo(KID_ID, "Kid", "avatar-3");

    // Reads the JSON body of a hand-made exception, as RestClient would for a real one.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // @Mock: a stand-in for the Auth Service client that does only what a test tells it to.
    @Mock
    private AuthClient authClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    // ------------------------------------------------------------------ AC-1: where login lands

    /**
     * Rule AC-1: an account with two profiles is sent to the picker after sign-in.
     * Sends: POST /login where Auth returns access "a.b.c" and refresh "R", and me("a.b.c") says
     * profileCount 2 with no profile selected.
     * Expects: "redirect:/profiles"; both cookies still written.
     */
    @Test
    void login_withTwoProfiles_redirectsToPicker() {
        AccountPageController controller = new AccountPageController(authClient, subscriptionClient, new TokenCookie());
        when(authClient.login("debra@example.test", "correct-horse-battery")).thenReturn(tokens());
        when(authClient.me("a.b.c")).thenReturn(user(null, 2));
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.login("debra@example.test", "correct-horse-battery", response, new ExtendedModelMap());

        assertEquals("redirect:/profiles", view);
        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(anyStartsWith(cookies, "gf_token=a.b.c;"), "gf_token must be written: " + cookies);
        assertTrue(anyStartsWith(cookies, "gf_refresh=R;"), "gf_refresh must be written: " + cookies);
    }

    /**
     * Rule AC-1: an account with one profile goes straight home (the token already carries it).
     * Sends: POST /login where me("a.b.c") says profileCount 1, selectedProfileId 40.
     * Expects: "redirect:/".
     */
    @Test
    void login_withOneProfile_redirectsHome() {
        AccountPageController controller = new AccountPageController(authClient, subscriptionClient, new TokenCookie());
        when(authClient.login("debra@example.test", "correct-horse-battery")).thenReturn(tokens());
        when(authClient.me("a.b.c")).thenReturn(user(40L, 1));

        String view = controller.login("debra@example.test", "correct-horse-battery",
                new MockHttpServletResponse(), new ExtendedModelMap());

        assertEquals("redirect:/", view);
    }

    // ------------------------------------------------------------------ AC-2: picker and select

    /**
     * Rule AC-2: the picker lists every profile of the signed-in account.
     * Sends: GET /profiles with gf_token=T; me("T") is account 12; listProfiles("T", 12) returns
     * Debra and Kid.
     * Expects: view "profiles"; model "profiles" is that list.
     */
    @Test
    void picker_listsProfiles() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().profiles(signedInRequest(), model);

        assertEquals("profiles", view);
        assertEquals(List.of(DEBRA, KID), model.get("profiles"));
    }

    /**
     * Rule AC-2: without the sign-in cookie the picker asks the user to sign in.
     * Sends: GET /profiles with no cookies.
     * Expects: "redirect:/login"; Auth never called.
     */
    @Test
    void picker_withoutToken_redirectsToLogin() {
        String view = controller().profiles(new MockHttpServletRequest(), new ExtendedModelMap());

        assertEquals("redirect:/login", view);
        verifyNoInteractions(authClient);
    }

    /**
     * Rule AC-2 (idea.md "Done when" 2): choosing a profile sends the refresh cookie's value to
     * Auth and stores the new access token in gf_token only.
     * Sends: POST /profiles/41/select with gf_token=T and gf_refresh=the-refresh-value; Auth's
     * select returns token "new.token".
     * Expects: authClient.selectProfile("T", 12, 41, "the-refresh-value"); a Set-Cookie
     * gf_token=new.token; no gf_refresh Set-Cookie; "redirect:/".
     */
    @Test
    void select_sendsRefreshValue_andSetsNewAccessCookie() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        when(authClient.selectProfile("T", ACCOUNT_ID, KID_ID, REFRESH))
                .thenReturn(new SelectedProfileToken("new.token", 900));
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller().selectProfile(KID_ID, signedInRequest(), response);

        assertEquals("redirect:/", view);
        verify(authClient).selectProfile("T", ACCOUNT_ID, KID_ID, REFRESH);
        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(anyStartsWith(cookies, "gf_token=new.token;"), "new gf_token cookie missing: " + cookies);
        // SECURITY: the refresh token is not touched by a profile switch.
        assertFalse(anyStartsWith(cookies, "gf_refresh="), "gf_refresh must not be rewritten: " + cookies);
    }

    /**
     * Rule AC-2: select needs the refresh cookie; without it the user signs in again.
     * Sends: POST /profiles/41/select with gf_token=T only.
     * Expects: "redirect:/login"; selectProfile never called.
     */
    @Test
    void select_withoutRefreshCookie_redirectsToLogin() {
        // lenient: the controller may or may not look up the account before checking the cookie.
        lenient().when(authClient.me("T")).thenReturn(user(null, 2));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"));

        String view = controller().selectProfile(KID_ID, request, new MockHttpServletResponse());

        assertEquals("redirect:/login", view);
        verify(authClient, never()).selectProfile(anyString(), anyLong(), anyLong(), anyString());
    }

    /**
     * Rule (contract): every profile page needs the sign-in cookie.
     * Sends: POST /profiles/41/select with gf_refresh only (no gf_token).
     * Expects: "redirect:/login"; Auth never called.
     */
    @Test
    void select_withoutToken_redirectsToLogin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_refresh", REFRESH));

        String view = controller().selectProfile(KID_ID, request, new MockHttpServletResponse());

        assertEquals("redirect:/login", view);
        verifyNoInteractions(authClient);
    }

    // ------------------------------------------------------------------ AC-3: /account/profiles

    /**
     * Rule AC-3: the management page lists the profiles and offers the eight avatars.
     * Sends: GET /account/profiles with gf_token=T.
     * Expects: view "account-profiles"; model "profiles" is the list; model "avatars" is
     * avatar-1 to avatar-8.
     */
    @Test
    void manage_showsProfilesAndAvatars() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().accountProfiles(signedInRequest(), model);

        assertEquals("account-profiles", view);
        assertEquals(List.of(DEBRA, KID), model.get("profiles"));
        assertEquals(List.of("avatar-1", "avatar-2", "avatar-3", "avatar-4",
                "avatar-5", "avatar-6", "avatar-7", "avatar-8"), model.get("avatars"));
    }

    /**
     * Rule AC-3: a new profile is created with the chosen name and avatar.
     * Sends: POST /account/profiles name=Kid avatarId=avatar-3 with gf_token=T.
     * Expects: authClient.createProfile("T", 12, "Kid", "avatar-3");
     * "redirect:/account/profiles?created".
     */
    @Test
    void create_success_redirectsWithCreated() {
        when(authClient.me("T")).thenReturn(user(null, 1));

        String view = controller().createProfile("Kid", "avatar-3", signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account/profiles?created", view);
        verify(authClient).createProfile("T", ACCOUNT_ID, "Kid", "avatar-3");
    }

    /**
     * Rule AC-3 (idea.md "Done when" 3): the sixth profile's 409 message is shown on the page,
     * with what the user typed kept in the form.
     * Sends: POST /account/profiles name=Sixth avatarId=avatar-2 while Auth answers 409
     * {"message":"An account can have up to five profiles"}.
     * Expects: view "account-profiles"; createError is that message; name "Sixth" and avatarId
     * "avatar-2" kept; profiles and avatars in the model.
     */
    @Test
    void create_sixthProfile_showsServiceMessage() {
        when(authClient.me("T")).thenReturn(user(null, 5));
        doThrow(conflict("An account can have up to five profiles"))
                .when(authClient).createProfile("T", ACCOUNT_ID, "Sixth", "avatar-2");
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().createProfile("Sixth", "avatar-2", signedInRequest(), model);

        assertEquals("account-profiles", view);
        assertEquals("An account can have up to five profiles", model.get("createError"));
        assertEquals("Sixth", model.get("name"));
        assertEquals("avatar-2", model.get("avatarId"));
        assertEquals(List.of(DEBRA, KID), model.get("profiles"));
        assertTrue(model.containsAttribute("avatars"), "avatars must be in the model");
    }

    /**
     * Rule AC-3: rename and avatar change are one form.
     * Sends: POST /account/profiles/41 name=Kiddo avatarId=avatar-5 with gf_token=T.
     * Expects: authClient.updateProfile("T", 12, 41, "Kiddo", "avatar-5");
     * "redirect:/account/profiles?saved".
     */
    @Test
    void update_success_redirectsWithSaved() {
        when(authClient.me("T")).thenReturn(user(null, 2));

        String view = controller().updateProfile(KID_ID, "Kiddo", "avatar-5", signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account/profiles?saved", view);
        verify(authClient).updateProfile("T", ACCOUNT_ID, KID_ID, "Kiddo", "avatar-5");
    }

    /**
     * Rule (contract): a refused rename shows the service's message next to that profile's form.
     * Sends: POST /account/profiles/41 name=Debra while Auth answers 400
     * {"message":"A profile with this name already exists"}.
     * Expects: view "account-profiles"; editError is that message; editProfileId is 41.
     */
    @Test
    void update_refused_showsEditError() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        doThrow(clientError(HttpStatus.BAD_REQUEST, "A profile with this name already exists"))
                .when(authClient).updateProfile("T", ACCOUNT_ID, KID_ID, "Debra", "avatar-3");
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().updateProfile(KID_ID, "Debra", "avatar-3", signedInRequest(), model);

        assertEquals("account-profiles", view);
        assertEquals("A profile with this name already exists", model.get("editError"));
        assertEquals(KID_ID, model.get("editProfileId"));
    }

    /**
     * Rule AC-3: deleting asks first, on a page naming the profile.
     * Sends: GET /account/profiles/41/delete with gf_token=T; the list holds Debra and Kid.
     * Expects: view "profile-delete"; model "profile" is Kid.
     */
    @Test
    void deleteConfirmation_showsTheProfile() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().deleteConfirmation(KID_ID, signedInRequest(), model);

        assertEquals("profile-delete", view);
        assertEquals(KID, model.get("profile"));
    }

    /**
     * Rule (contract): an id that is not one of the account's profiles goes back to the list.
     * Sends: GET /account/profiles/99/delete; the list holds Debra and Kid.
     * Expects: "redirect:/account/profiles".
     */
    @Test
    void deleteConfirmation_unknownProfile_redirectsToList() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String view = controller().deleteConfirmation(99L, signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account/profiles", view);
    }

    /**
     * Rule AC-3: the confirmed delete removes the profile.
     * Sends: POST /account/profiles/41/delete with gf_token=T.
     * Expects: authClient.deleteProfile("T", 12, 41); "redirect:/account/profiles?deleted".
     */
    @Test
    void delete_success_redirectsWithDeleted() {
        when(authClient.me("T")).thenReturn(user(null, 2));

        String view = controller().deleteProfile(KID_ID, signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account/profiles?deleted", view);
        verify(authClient).deleteProfile("T", ACCOUNT_ID, KID_ID);
    }

    /**
     * Rule AC-3: the last profile's 409 message is shown on the page.
     * Sends: POST /account/profiles/41/delete while Auth answers 409
     * {"message":"You cannot delete your last profile"}.
     * Expects: view "account-profiles"; deleteError is that message; the list still shown.
     */
    @Test
    void delete_lastProfile_showsServiceMessage() {
        when(authClient.me("T")).thenReturn(user(null, 1));
        doThrow(conflict("You cannot delete your last profile"))
                .when(authClient).deleteProfile("T", ACCOUNT_ID, KID_ID);
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(KID));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().deleteProfile(KID_ID, signedInRequest(), model);

        assertEquals("account-profiles", view);
        assertEquals("You cannot delete your last profile", model.get("deleteError"));
        assertEquals(List.of(KID), model.get("profiles"));
    }

    /**
     * Rule (contract): every /account/profiles method needs the sign-in cookie.
     * Sends: each GET and POST with no cookies.
     * Expects: "redirect:/login" for all; Auth never called.
     */
    @Test
    void managementPages_withoutToken_redirectToLogin() {
        ProfilePageController controller = controller();

        assertEquals("redirect:/login", controller.accountProfiles(new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.createProfile("Kid", "avatar-3",
                new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.updateProfile(KID_ID, "Kid", "avatar-3",
                new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.deleteConfirmation(KID_ID,
                new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.deleteProfile(KID_ID,
                new MockHttpServletRequest(), new ExtendedModelMap()));
        verifyNoInteractions(authClient);
    }

    /**
     * Rule (contract): the avatar circle shows the name's first character in upper case, or "?"
     * for a blank name.
     * Sends: ProfileInfo with names "kid", "Debra" and " ".
     * Expects: "K", "D" and "?".
     */
    @Test
    void initial_isFirstCharacterUpperCase() {
        assertEquals("K", new ProfileInfo(1L, "kid", "avatar-1").initial());
        assertEquals("D", new ProfileInfo(2L, "Debra", "avatar-1").initial());
        assertEquals("?", new ProfileInfo(3L, " ", "avatar-1").initial());
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with this test's mock and a real TokenCookie */
    private ProfilePageController controller() {
        return new ProfilePageController(authClient, new TokenCookie());
    }

    /** @return a successful login's tokens: access "a.b.c", refresh "R" */
    private static TokenResult tokens() {
        return new TokenResult("a.b.c", "Bearer", 900, "R", Instant.parse("2026-12-14T12:00:00Z"));
    }

    /**
     * Run 10 review. Rule: a profile that no longer exists cannot show its error at a form, so the
     * page says so at the top.
     * Sends: updateProfile(41, ...) where Auth answers 404.
     * Expects: "redirect:/account/profiles?notFound".
     */
    @Test
    void update_unknownProfile_redirectsWithNotice() {
        when(authClient.me("T")).thenReturn(user(null, 2));
        doThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", null, null, null))
                .when(authClient).updateProfile("T", ACCOUNT_ID, KID_ID, "Kiddo", "avatar-5");

        String view = controller().updateProfile(KID_ID, "Kiddo", "avatar-5", signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account/profiles?notFound", view);
    }

    /**
     * Run 10 review. Rule: deleting the profile in use sends the user to choose again, because the
     * access token still names the deleted profile.
     * Sends: deleteProfile(41) while me() says profile 41 is selected.
     * Expects: "redirect:/profiles".
     */
    @Test
    void delete_profileInUse_goesToThePicker() {
        when(authClient.me("T")).thenReturn(user(KID_ID, 2));

        String view = controller().deleteProfile(KID_ID, signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/profiles", view);
        verify(authClient).deleteProfile("T", ACCOUNT_ID, KID_ID);
    }

    /**
     * @param selectedProfileId the profile in the token, or null
     * @param profileCount      how many profiles the account has
     * @return account 12 as /api/users/me returns it
     */
    static UserProfile user(Long selectedProfileId, long profileCount) {
        return new UserProfile(ACCOUNT_ID, "debra_s", "debra@example.test", "USER", "US", false,
                selectedProfileId, profileCount);
    }

    /** @return a browser request with gf_token=T and gf_refresh=the-refresh-value */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"), new Cookie("gf_refresh", REFRESH));
        return request;
    }

    /**
     * @param message the service's message
     * @return the 409 RestClient throws for {"message": message}
     */
    static HttpClientErrorException conflict(String message) {
        return clientError(HttpStatus.CONFLICT, message);
    }

    /**
     * Builds the exception RestClient throws for a 4xx with body {"message": message}. A hand-made
     * exception has no body reader, so one is set: getResponseBodyAs(ApiError.class) then works as
     * it does for a real response, and getResponseBodyAsString returns the JSON text.
     *
     * @param status  the 4xx status
     * @param message the service's message
     * @return the matching HttpClientErrorException subclass
     */
    static HttpClientErrorException clientError(HttpStatus status, String message) {
        String json = "{\"message\":\"" + message + "\"}";
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException error = HttpClientErrorException.create(status, status.getReasonPhrase(),
                headers, json.getBytes(UTF_8), UTF_8);
        error.setBodyConvertFunction(type -> JSON.readValue(json, type.toClass()));
        return error;
    }

    /** @return true when one of the headers starts with the prefix */
    private static boolean anyStartsWith(List<String> headers, String prefix) {
        for (String header : headers) {
            if (header.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
