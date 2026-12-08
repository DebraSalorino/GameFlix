package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditPage;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The administrator's audit page, which shows the three services' audit logs in one table (run
 * 22-audit-viewer, spec.md AC-1 to AC-5 and the web-frontend contract; idea.md "Behavior",
 * "Constraints" and "Done when" 2 to 4; docs/SPEC-R2.md section 8.3; REQ-ADM-024).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link AdminAuditPageController}, the
 * real {@link AuditLogMerger}, the error advice (which adds {@code signedIn}, {@code currentProfile}
 * and {@code isAdmin} to every page), the profile check, the interceptors (including
 * {@link AdminInterceptor}, which turns every non-administrator away) and Thymeleaf, with Mockito
 * stand-ins for the three service clients. It sends requests through MockMvc and reads the HTML.
 * No server, network or service.
 */
// @WebMvcTest(AdminAuditPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AdminAuditPageController.class)
// @Import: also create these beans in the slice (the merger, cookie helper, the three interceptors,
// the limiter, the configuration that registers the interceptors, the error advice and the profile check).
@Import({AuditLogMerger.class, TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class,
        RateLimiter.class, AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AdminAuditPagesWebTest {

    // The seeded administrator and an ordinary user, as GET /api/users/me describes them.
    private static final UserProfile ADMIN = new UserProfile(1L, "admin", "admin@gameflix.test", "ADMIN", "US",
            false, null, 0);
    private static final UserProfile USER = new UserProfile(12L, "debra_s", "debra@example.test", "USER", "US",
            false, null, 1);

    // One example row per service (idea.md "Behavior"), at three different times on the same day.
    private static final AuditEntry LOCKED = entry(3L, "2026-12-07T10:00:00Z", "ACCOUNT_LOCKED", "USER", "12",
            "corr-auth");
    private static final AuditEntry GAME_CREATED = entry(8L, "2026-12-07T11:00:00Z", "GAME_CREATED", "GAME", "7",
            "corr-catalog");
    private static final AuditEntry OVERRIDE_CREATED = entry(5L, "2026-12-07T12:00:00Z", "OVERRIDE_CREATED",
            "OVERRIDE", "70", "corr-subscription");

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
    AdminAuditPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ who may see the page

    /**
     * Rule AC-5 (idea.md "Done when" 4; SPEC-R2 8.3): an ordinary user gets the 404 page and no
     * audit log is fetched.
     * Sends: GET /admin/audit with gf_token=T where me("T") has role USER.
     * Expects: 404; "We could not find that page."; adminAudit never called on any client.
     */
    @Test
    void audit_forUser_isThe404Page() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        String html = mockMvc.perform(get("/admin/audit").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("We could not find that page."), "the 404 page: " + html);
        verify(authClient, never()).adminAudit(anyString(), anyInt());
        verify(catalogClient, never()).adminAudit(anyString(), anyInt());
        verify(subscriptionClient, never()).adminAudit(anyString(), anyInt());
    }

    /**
     * Rule (AdminInterceptor, run 20): a visitor who is not signed in is sent to sign in.
     * Sends: GET /admin/audit with no cookie.
     * Expects: a redirect to /login.
     */
    @Test
    void audit_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(get("/admin/audit").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    // ------------------------------------------------------------------ merging

    /**
     * Rule AC-1 (idea.md "Done when" 2): by default the page merges the three services newest
     * first.
     * Sends: GET /admin/audit as ADMIN; Auth answers ACCOUNT_LOCKED (10:00), Catalog GAME_CREATED
     * (11:00), Subscription OVERRIDE_CREATED (12:00).
     * Expects: 200; OVERRIDE_CREATED before GAME_CREATED before ACCOUNT_LOCKED in the HTML; each
     * client asked for page 0; the service names shown; landmarks; no "<script".
     */
    @Test
    void audit_default_mergesThreeServicesNewestFirst() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(GAME_CREATED));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(OVERRIDE_CREATED));

        String html = page("/admin/audit");

        int override = html.indexOf("OVERRIDE_CREATED");
        int game = html.indexOf("GAME_CREATED");
        int locked = html.indexOf("ACCOUNT_LOCKED");
        assertTrue(override >= 0 && game >= 0 && locked >= 0, "all three rows shown: " + html);
        assertTrue(override < game, "12:00 Subscription row before 11:00 Catalog row");
        assertTrue(game < locked, "11:00 Catalog row before 10:00 Auth row");
        assertTrue(html.contains("Auth") && html.contains("Catalog") && html.contains("Subscription"),
                "service names shown");
        assertFalse(Pattern.compile("class=\"[^\"]*audit-same-request").matcher(html).find(),
                "different correlation ids are not marked as the same request");
        verify(authClient).adminAudit("T", 0);
        verify(catalogClient).adminAudit("T", 0);
        verify(subscriptionClient).adminAudit("T", 0);
        assertLandmarks(html);
    }

    /**
     * Rule AC-1 (spec.md contract: "All: pages 0 to page of each service, so the merged page is
     * exact"): for page 1 of all services, each client is asked for its pages 0 and 1.
     * Sends: GET /admin/audit?service=all&amp;page=1 as ADMIN.
     * Expects: 200; adminAudit("T", 0) and adminAudit("T", 1) on each of the three clients, and
     * never page 2.
     */
    @Test
    void audit_allPageOne_asksEachServiceForPagesZeroAndOne() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(GAME_CREATED));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(OVERRIDE_CREATED));

        page("/admin/audit?service=all&page=1");

        verify(authClient).adminAudit("T", 0);
        verify(authClient).adminAudit("T", 1);
        verify(catalogClient).adminAudit("T", 0);
        verify(catalogClient).adminAudit("T", 1);
        verify(subscriptionClient).adminAudit("T", 0);
        verify(subscriptionClient).adminAudit("T", 1);
        verify(authClient, never()).adminAudit("T", 2);
        verify(catalogClient, never()).adminAudit("T", 2);
        verify(subscriptionClient, never()).adminAudit("T", 2);
    }

    // ------------------------------------------------------------------ filter

    /**
     * Rule AC-2 (idea.md "Behavior"): the filter shows one service only, at the requested page.
     * Sends: GET /admin/audit?service=catalog&amp;page=2 as ADMIN.
     * Expects: 200; GAME_CREATED shown; catalogClient.adminAudit("T", 2) called; Auth and
     * Subscription never asked for their audit logs.
     */
    @Test
    void audit_catalogFilter_asksOnlyCatalogForThatPage() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(GAME_CREATED));

        String html = page("/admin/audit?service=catalog&page=2");

        assertTrue(html.contains("GAME_CREATED"), "the Catalog row: " + html);
        verify(catalogClient).adminAudit("T", 2);
        verify(authClient, never()).adminAudit(anyString(), anyInt());
        verify(subscriptionClient, never()).adminAudit(anyString(), anyInt());
    }

    /**
     * Rule (spec.md contract: "any other value is all"): an unknown filter value shows all
     * services.
     * Sends: GET /admin/audit?service=billing as ADMIN.
     * Expects: 200; each of the three clients asked for page 0; all three rows shown.
     */
    @Test
    void audit_unknownService_actsAsAll() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(GAME_CREATED));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(OVERRIDE_CREATED));

        String html = page("/admin/audit?service=billing");

        assertTrue(html.contains("ACCOUNT_LOCKED") && html.contains("GAME_CREATED")
                && html.contains("OVERRIDE_CREATED"), "all three rows: " + html);
        verify(authClient).adminAudit("T", 0);
        verify(catalogClient).adminAudit("T", 0);
        verify(subscriptionClient).adminAudit("T", 0);
    }

    /**
     * Rule (spec.md "Template"; SPEC-R2 8.3 accessibility): the filter is a labelled select named
     * service with the four choices.
     * Sends: GET /admin/audit as ADMIN.
     * Expects: 200; a select named service with an id and a label for it; the options All services,
     * Auth, Catalog and Subscription.
     */
    @Test
    void audit_hasALabelledServiceSelect() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());

        String html = page("/admin/audit");

        assertLabelled(html, "service");
        assertTrue(html.contains("<select"), "the filter is a select");
        assertTrue(html.contains("All services"), "the All services option");
        for (String value : List.of("all", "auth", "catalog", "subscription")) {
            assertTrue(html.contains("value=\"" + value + "\""), "option value " + value + ": " + html);
        }
    }

    // ------------------------------------------------------------------ one service down

    /**
     * Rule AC-4 (idea.md "Done when" 3): when one service cannot be reached, the page shows the
     * other services' rows and names the missing one.
     * Sends: GET /admin/audit as ADMIN; Catalog throws ResourceAccessException.
     * Expects: 200; ACCOUNT_LOCKED and OVERRIDE_CREATED shown; "Not shown: Catalog could not be
     * reached."
     */
    @Test
    void audit_oneServiceUnreachable_showsTheOthersAndNamesIt() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenThrow(new ResourceAccessException("down"));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(OVERRIDE_CREATED));

        String html = page("/admin/audit");

        assertTrue(html.contains("ACCOUNT_LOCKED"), "the Auth row is still shown: " + html);
        assertTrue(html.contains("OVERRIDE_CREATED"), "the Subscription row is still shown");
        assertTrue(html.contains("Not shown: Catalog could not be reached."), "the notice: " + html);
    }

    // ------------------------------------------------------------------ same request

    /**
     * Rule AC-3 (idea.md "Behavior"): rows sharing a correlation id with the row above are
     * visibly grouped.
     * Sends: GET /admin/audit as ADMIN; Catalog GAME_CREATED (11:00:01) and Subscription
     * OVERRIDE_CREATED (11:00:00) both with correlation id corr-shared.
     * Expects: 200; the text "same request"; a row with the class audit-same-request.
     */
    @Test
    void audit_rowsSharingACorrelationId_areMarkedSameRequest() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(8L, "2026-12-07T11:00:01Z", "GAME_CREATED", "GAME", "7", "corr-shared")));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(5L, "2026-12-07T11:00:00Z", "OVERRIDE_CREATED", "OVERRIDE", "70", "corr-shared")));

        String html = page("/admin/audit");

        assertTrue(html.contains("same request"), "the same request marker: " + html);
        assertTrue(Pattern.compile("<tr[^>]*class=\"[^\"]*audit-same-request").matcher(html).find(),
                "the grouped row has the class audit-same-request: " + html);
    }

    // ------------------------------------------------------------------ escaping

    /**
     * Rule AC-5 (idea.md "Constraints"): before and after values are shown as text, escaped.
     * Sends: GET /admin/audit as ADMIN; one Catalog row whose beforeJson is {"title":"&lt;b&gt;x&lt;/b&gt;"}.
     * Expects: 200; the HTML contains &amp;lt;b&amp;gt;x and never the raw tag &lt;b&gt;x&lt;/b&gt;.
     */
    @Test
    void audit_beforeValue_isEscaped() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        AuditEntry withMarkup = new AuditEntry(9L, Instant.parse("2026-12-07T11:00:00Z"), 1L, "ADMIN",
                "GAME_UPDATED", "GAME", "7", "SUCCESS", "172.18.0.1", "corr-markup",
                "{\"title\":\"<b>x</b>\"}", "{\"title\":\"plain\"}");
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(withMarkup));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());

        String html = page("/admin/audit");

        assertTrue(html.contains("&lt;b&gt;x&lt;/b&gt;"), "the before value is escaped: " + html);
        assertFalse(html.contains("<b>x</b>"), "the raw markup never reaches the page");
    }

    // ------------------------------------------------------------------ paging

    /**
     * Rule (spec.md "Template"; idea.md "Behavior": paging of 50): when more rows exist, an
     * "Older" link goes to the next page and keeps the filter.
     * Sends: GET /admin/audit?service=auth as ADMIN; Auth's page 0 has 50 of 60 rows (2 pages).
     * Expects: 200; a link labelled Older whose href has service=auth and page=1.
     */
    @Test
    void audit_moreRows_hasAnOlderLinkKeepingTheFilter() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        List<AuditEntry> fifty = new ArrayList<>();
        for (int n = 1; n <= 50; n++) {
            fifty.add(entry((long) (100 - n), "2026-12-07T10:00:00Z", "ACCOUNT_LOCKED", "USER", "12", null));
        }
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(new AuditPage(fifty, 0, 50, 60L, 2));

        String html = page("/admin/audit?service=auth");

        Matcher older = Pattern.compile("<a[^>]*href=\"([^\"]*)\"[^>]*>\\s*Older").matcher(html);
        assertTrue(older.find(), "an Older link: " + html);
        String href = older.group(1);
        assertTrue(href.contains("service=auth"), "the Older link keeps the filter: " + href);
        assertTrue(href.contains("page=1"), "the Older link goes to page 1: " + href);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /**
     * Rule (run 22 review): a service answering 5xx counts as unreachable, like a refused
     * connection.
     * Sends: GET /admin/audit with an ADMIN token; Subscription throws 503, the others answer.
     * Expects: 200; Auth's and Catalog's rows; "Not shown: Subscription could not be reached."
     */
    @Test
    void audit_serviceAnswers503_isNamedAsMissing() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(GAME_CREATED));
        when(subscriptionClient.adminAudit(eq("T"), anyInt()))
                .thenThrow(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null));

        String html = page("/admin/audit");

        assertTrue(html.contains("ACCOUNT_LOCKED") && html.contains("GAME_CREATED"), "the others' rows: " + html);
        assertTrue(html.contains("Not shown: Subscription could not be reached."), "the notice");
    }

    /**
     * Rule (SPEC-R2 8.1; the run 21 review lesson): a 401 from one service is an expired sign-in,
     * not an outage, so it is not hidden behind the notice.
     * Sends: GET /admin/audit with an ADMIN token; Catalog throws 401.
     * Expects: a redirect to /login?expired.
     */
    @Test
    void audit_serviceAnswers401_signsOut() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit(eq("T"), anyInt()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "no", null, null, null));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(OVERRIDE_CREATED));

        mockMvc.perform(get("/admin/audit").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?expired"));
    }

    /**
     * Rule (spec.md contract): a negative page means page 0.
     * Sends: GET /admin/audit?service=auth&page=-3 with an ADMIN token.
     * Expects: 200; Auth asked for page 0 only; no "Newer" link.
     */
    @Test
    void audit_negativePage_isPageZero() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(LOCKED));

        String html = page("/admin/audit?service=auth&page=-3");

        verify(authClient).adminAudit("T", 0);
        verify(authClient, never()).adminAudit("T", -3);
        assertFalse(html.contains(">Newer<"), "no Newer link on the first page");
    }

    /**
     * Rule AC-1 end to end (run 22 review): page 1 of "all" shows exactly rows 51 to 100 of the
     * merged list, with a Newer link and no Older link.
     * Sends: GET /admin/audit?page=1 with an ADMIN token; Auth answers 50 rows on page 0 (ids 100
     * down to 51, newest first) and 20 on page 1 (ids 50 down to 31); Catalog and Subscription
     * have nothing.
     * Expects: "AUTH_50" and "AUTH_31" shown; "AUTH_51" not shown (it is on page 0); a "Newer"
     * link; no "Older" link.
     */
    @Test
    void audit_allPageOne_showsTheRightRows() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit("T", 0)).thenReturn(authPage(100, 51, 70));
        when(authClient.adminAudit("T", 1)).thenReturn(authPage(50, 31, 70));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());

        String html = page("/admin/audit?page=1");

        assertTrue(html.contains(">AUTH_50<") && html.contains(">AUTH_31<"), "rows 51 to 70 of the merged list");
        assertFalse(html.contains(">AUTH_51<"), "row 50 of the merged list belongs to page 0");
        assertTrue(html.contains(">Newer<"), "a Newer link on page 1");
        assertFalse(html.contains(">Older<"), "nothing older than row 70");
    }

    /**
     * Rule (run 22 review): a page number far past the end costs a few calls, not millions, and
     * is an empty page, not an error.
     * Sends: GET /admin/audit?page=2147483647 with an ADMIN token; every service has one row on
     * page 0 and nothing on page 1.
     * Expects: 200 with "No audit rows on this page."; no service asked for page 2.
     */
    @Test
    void audit_hugePage_stopsAtTheEnd() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit("T", 0)).thenReturn(pageOf(LOCKED));
        when(catalogClient.adminAudit("T", 0)).thenReturn(pageOf(GAME_CREATED));
        when(subscriptionClient.adminAudit("T", 0)).thenReturn(pageOf(OVERRIDE_CREATED));
        when(authClient.adminAudit("T", 1)).thenReturn(pageOf());
        when(catalogClient.adminAudit("T", 1)).thenReturn(pageOf());
        when(subscriptionClient.adminAudit("T", 1)).thenReturn(pageOf());

        String html = page("/admin/audit?page=2147483647");

        assertTrue(html.contains("No audit rows on this page."), "an empty page: " + html);
        verify(authClient, never()).adminAudit("T", 2);
        verify(catalogClient, never()).adminAudit("T", 2);
        verify(subscriptionClient, never()).adminAudit("T", 2);
    }

    /**
     * @param newestId the first row's id (newest)
     * @param oldestId the last row's id
     * @param total    the service's total row count
     * @return one Auth page with actions "AUTH_{id}", one second apart, newest first
     */
    private static AuditPage authPage(int newestId, int oldestId, int total) {
        List<AuditEntry> content = new ArrayList<>();
        for (int id = newestId; id >= oldestId; id--) {
            content.add(entry((long) id, Instant.parse("2026-12-07T00:00:00Z").plusSeconds(id).toString(),
                    "AUTH_" + id, "USER", "12", null));
        }
        return new AuditPage(content, 0, 50, total, 2);
    }

    /**
     * @param id            the entry's id in its service
     * @param occurredAt    when it happened (ISO-8601, UTC)
     * @param action        the action name
     * @param resourceType  what kind of thing was changed
     * @param resourceId    which one
     * @param correlationId the request id, or null
     * @return an audit entry by administrator 1, outcome SUCCESS, no before or after value
     */
    private static AuditEntry entry(Long id, String occurredAt, String action, String resourceType,
                                    String resourceId, String correlationId) {
        return new AuditEntry(id, Instant.parse(occurredAt), 1L, "ADMIN", action, resourceType, resourceId,
                "SUCCESS", "172.18.0.1", correlationId, null, null);
    }

    /** @return one page (page 0, size 50) holding exactly the given entries */
    private static AuditPage pageOf(AuditEntry... entries) {
        List<AuditEntry> content = new ArrayList<>(List.of(entries));
        // An empty log has no pages; otherwise everything fits on page 0.
        int totalPages = 1;
        if (content.isEmpty()) {
            totalPages = 0;
        }
        return new AuditPage(content, 0, 50, content.size(), totalPages);
    }

    /**
     * Sends GET path with gf_token=T as a browser would, expects 200 and returns the HTML.
     */
    private String page(String path) throws Exception {
        return mockMvc.perform(get(path).cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * Checks that the form field named fieldName (an input, select or textarea) has an id and a
     * label for that id.
     */
    private static void assertLabelled(String html, String fieldName) {
        Matcher field = Pattern.compile("<(input|select|textarea)[^>]*name=\"" + fieldName + "\"[^>]*>").matcher(html);
        assertTrue(field.find(), "no field named " + fieldName + ": " + html);
        Matcher id = Pattern.compile("\\sid=\"([^\"]+)\"").matcher(field.group());
        assertTrue(id.find(), "the " + fieldName + " field needs an id: " + field.group());
        String idValue = id.group(1);
        assertTrue(Pattern.compile("<label[^>]*for=\"" + Pattern.quote(idValue) + "\"").matcher(html).find(),
                "no label for the " + fieldName + " field");
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the admin pages");
    }
}
