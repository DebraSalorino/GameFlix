package com.gameflix.web;

import static org.mockito.Mockito.verify;
import java.time.Instant;
import com.gameflix.web.dto.SelectedProfileToken;
import com.gameflix.web.dto.TokenResult;
import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered profile pages (run 10-profiles-pages, spec.md AC-2, AC-3, AC-4, AC-6; idea.md
 * "Done when" 3; docs/SPEC-R2.md sections 8.2 and 8.4).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the profile page controller, the error
 * advice (which adds {@code signedIn} and {@code currentProfile} to every page), the profile
 * check, both interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the
 * three service clients. It sends requests through MockMvc and reads the HTML. No server, network
 * or service.
 */
// @WebMvcTest(ProfilePageController.class): start only the web layer, with this one controller.
@WebMvcTest(ProfilePageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class ProfilePagesWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");
    private static final ProfileInfo KID = new ProfileInfo(41L, "Kid", "avatar-3");

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptors and controller.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    ProfilePagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-2 and AC-6: the picker shows "Who's playing?" and one avatar circle with the initial
     * and the name per profile, each a POST form, with the landmarks and no JavaScript.
     * Sends: GET /profiles with gf_token=T; the account (12) has Debra (avatar-1) and Kid
     * (avatar-3), none selected.
     * Expects: 200; "Who's playing?"; both names, initials D and K, avatar classes; a POST form
     * to /profiles/40/select and /profiles/41/select; header, main, footer; no "<script".
     */
    @Test
    void picker_rendersEachProfile() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String html = page(get("/profiles"));

        assertTrue(html.contains("Who's playing?"), "heading missing: " + html);
        assertTrue(html.contains("Debra") && html.contains("Kid"), "names missing");
        assertTrue(hasText(html, "D") && hasText(html, "K"), "initials missing");
        assertTrue(html.contains("avatar-1") && html.contains("avatar-3"), "avatar classes missing");
        assertTrue(html.contains("action=\"/profiles/40/select\""), "select form for Debra missing");
        assertTrue(html.contains("action=\"/profiles/41/select\""), "select form for Kid missing");
        assertTrue(html.toLowerCase().contains("method=\"post\""), "select must be a POST form");
        assertLandmarks(html);
    }

    /**
     * Rule AC-3 and AC-6: the management page has a create form with a labelled name field and
     * the eight avatars as radio buttons.
     * Sends: GET /account/profiles with gf_token=T; the account has Debra and Kid.
     * Expects: 200; an input named "name" whose id has a matching label; radio inputs with values
     * avatar-1 to avatar-8 (at least eight radios); a link to /account/profiles/41/delete; the
     * landmarks; no "<script".
     */
    @Test
    void managePage_rendersCreateForm() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String html = page(get("/account/profiles"));

        assertTrue(nameInputIsLabelled(html), "the name input needs a <label for=...>: " + html);
        for (int avatar = 1; avatar <= 8; avatar++) {
            assertTrue(html.contains("value=\"avatar-" + avatar + "\""), "avatar-" + avatar + " radio missing");
        }
        assertTrue(count(html, "type=\"radio\"") >= 8, "expected at least eight avatar radio buttons");
        assertTrue(html.contains("/account/profiles/41/delete"), "Delete link to the confirmation missing");
        assertLandmarks(html);
    }

    /**
     * Rule AC-3 (idea.md "Done when" 3): the sixth profile's 409 message is rendered on the page
     * next to the field, which is marked invalid.
     * Sends: POST /account/profiles name=Sixth avatarId=avatar-2 with gf_token=T while Auth answers
     * 409 {"message":"An account can have up to five profiles"}.
     * Expects: 200; the message text in the page; a field with class "is-invalid"; the landmarks.
     */
    @Test
    void createSixth_rendersServiceMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 5));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));
        doThrow(ProfilePagesTest.conflict("An account can have up to five profiles"))
                .when(authClient).createProfile("T", ACCOUNT_ID, "Sixth", "avatar-2");

        String html = page(post("/account/profiles").param("name", "Sixth").param("avatarId", "avatar-2"));

        assertTrue(html.contains("An account can have up to five profiles"), "409 message missing: " + html);
        assertTrue(html.contains("is-invalid"), "the field must be marked is-invalid");
        assertLandmarks(html);
    }

    /**
     * Rule AC-3: the delete confirmation names what is deleted and offers a POST Delete and a Cancel.
     * Sends: GET /account/profiles/41/delete with gf_token=T; the account has Debra and Kid.
     * Expects: 200; "This also deletes Kid's favorites and play history."; a POST form to
     * /account/profiles/41/delete; "Cancel"; the landmarks; no "<script".
     */
    @Test
    void deleteConfirmation_namesWhatIsDeleted() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String html = page(get("/account/profiles/41/delete"));

        assertTrue(html.contains("This also deletes Kid's favorites and play history."), "confirmation text missing: " + html);
        assertTrue(html.contains("action=\"/account/profiles/41/delete\""), "POST Delete form missing");
        assertTrue(html.contains("Cancel"), "Cancel link missing");
        assertLandmarks(html);
    }

    /**
     * Rule AC-4: the navigation shows the selected profile's avatar and name and "Switch profile".
     * Sends: GET /profiles with gf_token=T; me says selectedProfileId 41; the list holds Debra and
     * Kid (avatar-3).
     * Expects: the page's header contains "Kid", the class "avatar-3", "Switch profile" linking to
     * /profiles, and a link to /account/profiles.
     */
    @Test
    void navigation_showsSelectedProfile() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(41L, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String header = header(page(get("/profiles")));

        assertTrue(header.contains("Kid"), "profile name missing from the navigation: " + header);
        assertTrue(header.contains("avatar-3"), "avatar class missing from the navigation: " + header);
        assertTrue(header.contains("Switch profile"), "Switch profile link missing: " + header);
        assertTrue(header.contains("href=\"/profiles\""), "Switch profile must link to /profiles");
        assertTrue(header.contains("href=\"/account/profiles\""), "Profiles link missing");
    }

    /**
     * Rule AC-4: with no profile selected the navigation has no avatar and no profile name.
     * Sends: GET /profiles with gf_token=T; me says selectedProfileId null.
     * Expects: the header does not contain "Switch profile" or "Kid".
     */
    @Test
    void navigation_withoutSelectedProfile_showsNoProfile() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String header = header(page(get("/profiles")));

        assertFalse(header.contains("Switch profile"), "no profile is selected: " + header);
        assertFalse(header.contains("Kid"), "no profile is selected: " + header);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Run 10 review (blocker). Rule: when the access cookie has expired, the refresh done by
     * RefreshInterceptor rotates the refresh token, and selecting a profile must send the NEW
     * refresh token (the cookie's old one is used up).
     * Sends: POST /profiles/41/select with only gf_refresh=old-refresh; Auth's refresh returns
     * new-access / new-refresh.
     * Expects: 302 to /; selectProfile called with new-access and new-refresh.
     */
    @Test
    void select_afterAutomaticRefresh_sendsTheNewRefreshToken() throws Exception {
        when(authClient.refresh("old-refresh")).thenReturn(
                new TokenResult("new-access", "Bearer", 900, "new-refresh", Instant.parse("2026-12-14T12:00:00Z")));
        when(authClient.me("new-access")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.selectProfile("new-access", ACCOUNT_ID, 41L, "new-refresh"))
                .thenReturn(new SelectedProfileToken("chosen", 900));

        mockMvc.perform(post("/profiles/41/select")
                        .cookie(new Cookie("gf_refresh", "old-refresh"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection());

        verify(authClient).selectProfile("new-access", ACCOUNT_ID, 41L, "new-refresh");
    }

    /**
     * Run 10 review. Rule AC-3: "You cannot delete your last profile" appears on the page.
     * Sends: POST /account/profiles/41/delete; Auth answers 409 with that message.
     * Expects: 200 and the message in the HTML.
     */
    @Test
    void deleteLastProfile_rendersTheMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(KID));
        doThrow(ProfilePagesTest.conflict("You cannot delete your last profile"))
                .when(authClient).deleteProfile("T", ACCOUNT_ID, 41L);

        String html = page(post("/account/profiles/41/delete"));

        assertTrue(html.contains("You cannot delete your last profile"), "409 message missing: " + html);
    }

    /**
     * Sends the request with gf_token=T as a browser would, expects 200 and returns the HTML with
     * the apostrophe entities turned back into "'".
     */
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        String html = mockMvc.perform(request
                        .cookie(new Cookie("gf_token", "T"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // Thymeleaf may write ' as &#39;; the assertions compare the text the user reads.
        return html.replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
    }

    /** @return the part of the page from "<header" to "</header>" */
    private static String header(String html) {
        int start = html.indexOf("<header");
        int end = html.indexOf("</header>");
        assertTrue(start >= 0 && end > start, "header landmark missing");
        return html.substring(start, end);
    }

    /** @return true when the text appears on its own between tags (">K<", spaces allowed) */
    private static boolean hasText(String html, String text) {
        return Pattern.compile(">\\s*" + Pattern.quote(text) + "\\s*<").matcher(html).find();
    }

    /** @return true when an input named "name" has an id and a label points at that id */
    private static boolean nameInputIsLabelled(String html) {
        Matcher inputs = Pattern.compile("<input[^>]*>").matcher(html);
        while (inputs.find()) {
            String input = inputs.group();
            if (!input.contains("name=\"name\"")) {
                continue;
            }
            Matcher id = Pattern.compile("\\sid=\"([^\"]+)\"").matcher(input);
            if (id.find() && html.contains("for=\"" + id.group(1) + "\"")) {
                return true;
            }
        }
        return false;
    }

    /** @return how many times the text occurs in the page */
    private static int count(String html, String text) {
        int found = 0;
        int at = html.indexOf(text);
        while (at >= 0) {
            found++;
            at = html.indexOf(text, at + text.length());
        }
        return found;
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript (AC-6). */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the profile pages");
    }
}
