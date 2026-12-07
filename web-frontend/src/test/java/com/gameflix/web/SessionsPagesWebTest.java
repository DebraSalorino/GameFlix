package com.gameflix.web;

import com.gameflix.web.dto.ActiveSession;
import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.StartedSession;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered play page and account sessions table of run 18-sessions-and-heartbeat (spec.md
 * contract, play.html and Account page; AC-4; docs/SPEC-R2.md sections 8.2 and 8.5): the playing
 * page loads {@code /js/heartbeat.js} with the session id and interval and has an empty status
 * element; the account page's sessions table shows the profile name and the device.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link PlansPageWebTest} but with both
 * page controllers. It starts the controllers, the error advice, the profile check, both
 * interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the three
 * service clients. No server, network or service.
 */
// @WebMvcTest: start only the web layer, with these two controllers.
@WebMvcTest({SubscriptionPageController.class, AccountPageController.class})
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class SessionsPagesWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final Instant STARTED = Instant.parse("2026-12-08T12:00:00Z");

    // The account's profile that owns the session; deliberately not the selected one, so its name
    // can only come from the sessions table (the navigation bar shows the selected profile).
    private static final ProfileInfo KID = new ProfileInfo(41L, "Kiddo", "avatar-3");

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    SessionsPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 18, AC-4. Rule (contract play.html; SPEC-R2 8.5): when playing, the page loads
     * /js/heartbeat.js with data-session-id and data-interval-seconds and has a status element
     * id="heartbeat-status" with role="status".
     * Sends: POST /play/5 with gf_token=T and a Chrome-on-macOS User-Agent; the session 11 is
     * granted with heartbeatIntervalSeconds 60.
     * Expects: 200; "Now playing Ember Wastes Run"; a {@code <script src="/js/heartbeat.js"} tag
     * with data-session-id="11" and data-interval-seconds="60"; an element with
     * id="heartbeat-status" and role="status".
     */
    @Test
    void playing_loadsHeartbeatScript_andHasStatusElement() throws Exception {
        when(subscriptionClient.startSession(eq("T"), eq(5L), anyString()))
                .thenReturn(new StartedSession(11L, 5L, "Ember Wastes Run", STARTED, 60));

        String html = mockMvc.perform(post("/play/5")
                        .cookie(new Cookie("gf_token", "T"))
                        .header(HttpHeaders.USER_AGENT, PlayHeartbeatTest.CHROME_MAC)
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("Now playing Ember Wastes Run"), "not the playing page: " + html);
        String script = firstTag(html, "<script\\b[^>]*src=\"/js/heartbeat.js\"[^>]*>");
        assertTrue(html.contains("<script src=\"/js/heartbeat.js\""), "script tag must start <script src=\"/js/heartbeat.js\": " + script);
        assertTrue(script.contains("data-session-id=\"11\""), "data-session-id missing: " + script);
        assertTrue(script.contains("data-interval-seconds=\"60\""), "data-interval-seconds missing: " + script);
        String statusElement = firstTag(html, "<[a-z]+\\b[^>]*id=\"heartbeat-status\"[^>]*>");
        assertTrue(statusElement.contains("role=\"status\""), "status element needs role=\"status\": " + statusElement);
    }

    /**
     * Run 18, AC-4. Rule (contract Account page; SPEC-R2 8.2): the sessions table shows the
     * profile name (from the account's profiles) and the device.
     * Sends: GET /account with gf_token=T; account 12 with no profile selected; its profiles are
     * "Kiddo" (41); one active session of profile 41 on "Chrome on macOS".
     * Expects: 200; the sessions table contains "Kiddo" and "Chrome on macOS".
     */
    @Test
    void account_sessionsTable_showsProfileNameAndDevice() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(KID));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.empty());
        when(subscriptionClient.listSessions("T")).thenReturn(List.of(new ActiveSession(11L, 5L, "Ember Wastes Run",
                STARTED, STARTED.plusSeconds(60), 41L, "Chrome on macOS")));
        when(subscriptionClient.listInvoices("T")).thenReturn(List.of());

        String html = mockMvc.perform(get("/account")
                        .cookie(new Cookie("gf_token", "T"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String table = sessionsTable(html);
        assertTrue(table.contains("Kiddo"), "profile name missing from the sessions table: " + table);
        assertTrue(table.contains("Chrome on macOS"), "device missing from the sessions table: " + table);
    }

    /**
     * Run 18 review. Rule (spec.md Account page; assumptions 7): a session without a profile or
     * device (older sessions) shows "—" and the page still renders.
     * Sends: GET /account with gf_token=T; one active session with profileId null and device null.
     * Expects: 200; the sessions table contains "—".
     */
    @Test
    void account_sessionWithoutProfile_showsDash() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(KID));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.empty());
        when(subscriptionClient.listSessions("T")).thenReturn(List.of(new ActiveSession(12L, 5L, "Ember Wastes Run",
                STARTED, STARTED.plusSeconds(60), null, null)));
        when(subscriptionClient.listInvoices("T")).thenReturn(List.of());

        String html = mockMvc.perform(get("/account")
                        .cookie(new Cookie("gf_token", "T"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(sessionsTable(html).contains("—"), "a missing profile must show a dash");
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param html  the page
     * @param regex a pattern for one tag
     * @return the first tag matching it (the test fails when there is none)
     */
    private static String firstTag(String html, String regex) {
        Matcher tag = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(html);
        assertTrue(tag.find(), "no tag matching " + regex + " in: " + html);
        return tag.group();
    }

    /** @return the account page's text from "Active sessions" to the end of the next table */
    private static String sessionsTable(String html) {
        int start = html.indexOf("Active sessions");
        assertTrue(start >= 0, "\"Active sessions\" heading missing: " + html);
        int end = html.indexOf("</table>", start);
        assertTrue(end > start, "no sessions table after the heading: " + html);
        return html.substring(start, end);
    }
}
