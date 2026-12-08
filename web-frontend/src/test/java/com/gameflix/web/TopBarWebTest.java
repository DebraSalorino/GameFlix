package com.gameflix.web;

import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.UserProfile;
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

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The dark theme and the new top bar of run 30-design-foundation (spec.md AC-3 rendering part and
 * AC-5; idea.md "Done when" 3 and 5; docs/design/DESIGN.md "Components", top bar).
 *
 * <p>Three different pages load the self-hosted Bootstrap and gameflix.css and are in the dark
 * theme. The top bar shows Sign in and Register to a visitor; to a signed-in user it shows
 * Favorites and History, and a details menu whose summary is the profile chip, holding Account,
 * Profiles, Switch profile and Sign out; "Admin" only to an administrator. Every state has the
 * GAMEFLIX logo and a labelled search box that sends q to /.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link LoginPageWebTest} but with both
 * {@link AccountPageController} (/login, /register) and {@link SubscriptionPageController}
 * (/plans). It starts the interceptors, the error advice (which fills signedIn, isAdmin and
 * currentProfile for the header), the profile check and Thymeleaf, with Mockito stand-ins for the
 * three service clients. No server, network or service.
 */
// @WebMvcTest({...}): start only the web layer, with these two controllers.
@WebMvcTest({AccountPageController.class, SubscriptionPageController.class})
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class TopBarWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final Long PROFILE_ID = 41L;
    private static final String PROFILE_NAME = "Kid";

    // The header landmark, from its opening tag to its closing tag.
    private static final Pattern HEADER = Pattern.compile("<header\\b.*?</header>", Pattern.DOTALL);

    // A <summary> element with what is between its tags.
    private static final Pattern SUMMARY = Pattern.compile("<summary\\b[^>]*>(.*?)</summary>", Pattern.DOTALL);

    // A link with its href and what is between its tags.
    private static final Pattern LINK = Pattern.compile("<a\\b[^>]*\\bhref=\"([^\"]*)\"[^>]*>(.*?)</a>", Pattern.DOTALL);

    // A <form> element with its opening tag and its content.
    private static final Pattern FORM = Pattern.compile("(<form\\b[^>]*>)(.*?)</form>", Pattern.DOTALL);

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptors and controllers.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    TopBarWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ AC-3: theme and stylesheets

    /**
     * Rule AC-3 (idea.md Behavior): the sign-in page is in the dark theme and loads both
     * stylesheets from this site.
     * Sends: GET /login with no cookie.
     * Expects: 200; data-bs-theme="dark"; a stylesheet link to /css/bootstrap.min.css and one to
     * /css/gameflix.css.
     */
    @Test
    void loginPage_isDarkAndLoadsLocalStylesheets() throws Exception {
        String html = page(get("/login"));

        assertThemeAndStylesheets(html, "/login");
    }

    /**
     * Rule AC-3: the registration page is in the dark theme and loads both stylesheets from this site.
     * Sends: GET /register with no cookie.
     * Expects: 200; data-bs-theme="dark"; stylesheet links to /css/bootstrap.min.css and /css/gameflix.css.
     */
    @Test
    void registerPage_isDarkAndLoadsLocalStylesheets() throws Exception {
        String html = page(get("/register"));

        assertThemeAndStylesheets(html, "/register");
    }

    /**
     * Rule AC-3: the plans page is in the dark theme and loads both stylesheets from this site.
     * Sends: GET /plans with no cookie; the plan list is empty.
     * Expects: 200; data-bs-theme="dark"; stylesheet links to /css/bootstrap.min.css and /css/gameflix.css.
     */
    @Test
    void plansPage_isDarkAndLoadsLocalStylesheets() throws Exception {
        String html = page(get("/plans"));

        assertThemeAndStylesheets(html, "/plans");
    }

    // ------------------------------------------------------------------ AC-5: the top bar

    /**
     * Rule AC-5 (spec.md contract "Top bar"): a visitor sees Sign in and Register, and no account menu.
     * Sends: GET /login with no cookie.
     * Expects: 200; in the header, a link to /login with "Sign in" and one to /register with
     * "Register"; no "Sign out"; no details menu; the logo and the search form.
     */
    @Test
    void topBar_signedOut_showsSignInAndRegister() throws Exception {
        String header = header(page(get("/login")));

        assertLink(header, "/login", "Sign in");
        assertLink(header, "/register", "Register");
        assertFalse(header.contains("Sign out"), "a visitor cannot sign out: " + header);
        assertFalse(header.contains("<details"), "a visitor has no account menu: " + header);
        assertLogoAndSearch(header);
    }

    /**
     * Rule AC-5 (spec.md contract "Top bar"): a signed-in user with a selected profile sees the
     * profile chip as the summary of the account menu, Favorites and History, and the menu's
     * Account, Profiles, Switch profile and Sign out; not Admin.
     * Sends: GET /plans with gf_token=T; me("T") is role USER with profile 41 selected; the
     * profiles are Kid (41).
     * Expects: 200; in the header, "Kid" inside a summary; links to /favorites, /history, /account,
     * /account/profiles; "Switch profile"; a POST form to /logout; no link to /admin; no Sign in;
     * the logo and the search form.
     */
    @Test
    void topBar_signedInWithProfile_showsChipMenuAndLinks() throws Exception {
        givenSignedIn("USER");

        String header = header(page(get("/plans").cookie(new Cookie("gf_token", "T"))));

        assertTrue(summaryContains(header, PROFILE_NAME), "profile name not inside a <summary>: " + header);
        assertHasLink(header, "/favorites");
        assertHasLink(header, "/history");
        assertHasLink(header, "/account");
        assertHasLink(header, "/account/profiles");
        assertTrue(header.contains("Switch profile"), "\"Switch profile\" missing: " + header);
        assertTrue(hasPostForm(header, "/logout"), "no POST form to /logout: " + header);
        assertTrue(header.contains("Sign out"), "\"Sign out\" missing: " + header);
        assertFalse(header.contains("href=\"/admin\""), "a user who is not an administrator sees no Admin link");
        assertFalse(header.contains(">Sign in<"), "a signed-in user is not offered Sign in");
        assertLogoAndSearch(header);
    }

    /**
     * Rule AC-5 (spec.md contract "Top bar"; run 20): an administrator also sees "Admin".
     * Sends: GET /plans with gf_token=T; me("T") is role ADMIN with profile 41 selected.
     * Expects: 200; in the header, a link to /admin with the text "Admin"; the logo and the search form.
     */
    @Test
    void topBar_admin_showsAdminLink() throws Exception {
        givenSignedIn("ADMIN");

        String header = header(page(get("/plans").cookie(new Cookie("gf_token", "T"))));

        assertLink(header, "/admin", "Admin");
        assertLogoAndSearch(header);
    }

    /**
     * Rule (review finding 13): a visitor sees neither Favorites nor History, which need an account.
     * Sends: GET /login with no cookie.
     * Expects: 200; the header has no link to /favorites and none to /history.
     */
    @Test
    void topBar_signedOut_hidesFavoritesAndHistory() throws Exception {
        String header = header(page(get("/login")));

        assertFalse(header.contains("href=\"/favorites\""), "a visitor should not see Favorites: " + header);
        assertFalse(header.contains("href=\"/history\""), "a visitor should not see History: " + header);
    }

    /**
     * Rule (spec.md contract "Top bar"): signed in with no profile selected, the menu's summary says
     * "Account" and there is no "Switch profile" (nothing is selected yet).
     * Sends: GET /plans with gf_token=T; me("T") is role USER with no selected profile.
     * Expects: 200; a summary containing "Account"; no "Switch profile"; still the Sign out form.
     */
    @Test
    void topBar_signedInWithoutProfile_showsAccountChip() throws Exception {
        when(authClient.me("T")).thenReturn(new UserProfile(ACCOUNT_ID, "debra_s", "debra@example.test",
                "USER", "US", false, null, 1));

        String header = header(page(get("/plans").cookie(new Cookie("gf_token", "T"))));

        Matcher summary = SUMMARY.matcher(header);
        assertTrue(summary.find() && summary.group(1).contains("Account"), "the chip should say Account: " + header);
        assertFalse(header.contains("Switch profile"), "no profile is selected, so nothing to switch: " + header);
        assertTrue(header.contains("action=\"/logout\""), "the Sign out form is missing: " + header);
    }

    /**
     * Rule (DESIGN.md "Top bar": the active link is marked): on /plans the Plans link, and only
     * it, has aria-current="page".
     * Sends: GET /plans with no cookie.
     * Expects: 200; exactly one aria-current="page" in the header, on the link to /plans.
     */
    @Test
    void topBar_marksTheCurrentPage() throws Exception {
        String header = header(page(get("/plans")));

        Matcher marked = Pattern.compile("<a\\b[^>]*aria-current=\"page\"[^>]*>").matcher(header);
        assertTrue(marked.find(), "no link is marked as the current page: " + header);
        assertTrue(marked.group().contains("href=\"/plans\""), "the wrong link is marked: " + marked.group());
        assertFalse(marked.find(), "more than one link is marked as the current page: " + header);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Stubs a signed-in account with profile Kid (41) selected.
     *
     * @param role USER or ADMIN
     */
    private void givenSignedIn(String role) {
        when(authClient.me("T")).thenReturn(new UserProfile(ACCOUNT_ID, "debra_s", "debra@example.test",
                role, "US", false, PROFILE_ID, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID))
                .thenReturn(List.of(new ProfileInfo(PROFILE_ID, PROFILE_NAME, "avatar-3")));
    }

    /**
     * Sends the request as a browser would, expects 200 and returns the HTML.
     *
     * @param request the GET request, with or without the sign-in cookie
     * @return the HTML, with Thymeleaf's escaped apostrophes turned back into '
     */
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        String html = mockMvc.perform(request.accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);
        return html.replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
    }

    /**
     * @param html the page
     * @return the header landmark's HTML (fails the test when there is none)
     */
    private static String header(String html) {
        Matcher matcher = HEADER.matcher(html);
        assertTrue(matcher.find(), "no <header> on the page: " + html);
        return matcher.group();
    }

    /** Checks the dark theme and the two local stylesheet links (AC-3). */
    private static void assertThemeAndStylesheets(String html, String path) {
        assertTrue(html.contains("data-bs-theme=\"dark\""), path + " is not in the dark theme: " + html);
        assertTrue(hasStylesheet(html, "/css/bootstrap.min.css"), path + " does not link /css/bootstrap.min.css");
        assertTrue(hasStylesheet(html, "/css/gameflix.css"), path + " does not link /css/gameflix.css");
    }

    /**
     * @param html some HTML
     * @param href the stylesheet address
     * @return true when a {@code <link rel="stylesheet">} points at it
     */
    private static boolean hasStylesheet(String html, String href) {
        Matcher matcher = Pattern.compile("<link\\b[^>]*>").matcher(html);
        while (matcher.find()) {
            String tag = matcher.group();
            if (tag.contains("rel=\"stylesheet\"") && tag.contains("href=\"" + href + "\"")) {
                return true;
            }
        }
        return false;
    }

    /** Checks that a link to href exists whose visible text (tags removed) is exactly text. */
    private static void assertLink(String html, String href, String text) {
        Matcher matcher = LINK.matcher(html);
        while (matcher.find()) {
            if (matcher.group(1).equals(href) && visibleText(matcher.group(2)).equals(text)) {
                return;
            }
        }
        throw new AssertionError("no link to " + href + " with the text \"" + text + "\": " + html);
    }

    /** Checks that some link points at exactly href. */
    private static void assertHasLink(String html, String href) {
        assertTrue(html.contains("href=\"" + href + "\""), "no link to " + href + ": " + html);
    }

    /**
     * @param html some HTML
     * @param text the text to look for
     * @return true when some {@code <summary>} holds the text
     */
    private static boolean summaryContains(String html, String text) {
        Matcher matcher = SUMMARY.matcher(html);
        while (matcher.find()) {
            if (visibleText(matcher.group(1)).contains(text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param html   some HTML
     * @param action the form action
     * @return true when a form with that action has method="post"
     */
    private static boolean hasPostForm(String html, String action) {
        Matcher matcher = FORM.matcher(html);
        while (matcher.find()) {
            String tag = matcher.group(1);
            if (tag.contains("action=\"" + action + "\"") && tag.toLowerCase().contains("method=\"post\"")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks the parts every state of the top bar has: the logo, with "FLIX" in a span of class
     * gf-logo-flix, linking /; and a GET search form to / with an input named q that has a label.
     */
    private static void assertLogoAndSearch(String header) {
        assertTrue(header.contains("gf-logo-flix"), "logo without the gf-logo-flix span: " + header);
        Matcher logo = Pattern.compile("<span\\b[^>]*gf-logo-flix[^>]*>\\s*FLIX\\s*</span>").matcher(header);
        assertTrue(logo.find(), "\"FLIX\" is not in the gf-logo-flix span: " + header);

        Matcher form = FORM.matcher(header);
        boolean found = false;
        while (form.find() && !found) {
            String tag = form.group(1);
            String body = form.group(2);
            String method = "get";
            Matcher methodMatcher = Pattern.compile("method=\"([^\"]*)\"").matcher(tag);
            if (methodMatcher.find()) {
                method = methodMatcher.group(1).toLowerCase();
            }
            if (tag.contains("action=\"/\"") && method.equals("get") && hasLabelledQ(body, header)) {
                found = true;
            }
        }
        assertTrue(found, "no GET search form to / with a labelled input named q: " + header);
    }

    /**
     * @param formBody the HTML inside a form
     * @param header   the whole header, where a {@code <label for>} may also sit
     * @return true when an input named q has a label: a {@code <label for>} naming its id, or the
     *         input sits inside a {@code <label>}
     */
    private static boolean hasLabelledQ(String formBody, String header) {
        Matcher input = Pattern.compile("<input\\b[^>]*\\bname=\"q\"[^>]*>").matcher(formBody);
        if (!input.find()) {
            return false;
        }
        Matcher id = Pattern.compile("\\bid=\"([^\"]+)\"").matcher(input.group());
        if (id.find() && header.contains("for=\"" + id.group(1) + "\"")) {
            return true;
        }
        Matcher wrapped = Pattern.compile("<label\\b[^>]*>(?:(?!</label>).)*name=\"q\"", Pattern.DOTALL).matcher(formBody);
        return wrapped.find();
    }

    /**
     * @param html some HTML
     * @return its text with tags removed and spaces collapsed
     */
    private static String visibleText(String html) {
        return html.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
    }
}
