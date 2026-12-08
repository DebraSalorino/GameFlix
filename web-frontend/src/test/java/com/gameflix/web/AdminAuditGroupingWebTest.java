package com.gameflix.web;

import com.gameflix.web.dto.AuditEntry;
import com.gameflix.web.dto.AuditPage;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The audit page's rows grouped by request (run 37-admin-and-polish, spec.md AC-4 and the
 * contract row "Audit /admin/audit"; idea.md "Behavior" (audit viewer) and "Done when" 4;
 * docs/SPEC-R2.md section 8.3; REQ-ADM-024).
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link AdminAuditPagesWebTest}. It
 * starts {@link AdminAuditPageController}, the real {@link AuditLogMerger}, the error advice, the
 * profile check, the interceptors and Thymeleaf, with Mockito stand-ins for the three service
 * clients, and reads the HTML. No server, network or service.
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
class AdminAuditGroupingWebTest {

    // The seeded administrator, as GET /api/users/me describes him.
    private static final UserProfile ADMIN = new UserProfile(1L, "admin", "admin@gameflix.test", "ADMIN", "US",
            false, null, 0);

    // A table body, a details element and a rowgroup heading cell; group 1 is what is inside each.
    private static final Pattern TBODY = Pattern.compile("<tbody[^>]*>(.*?)</tbody>", Pattern.DOTALL);
    private static final Pattern DETAILS = Pattern.compile("<details[^>]*>(.*?)</details>", Pattern.DOTALL);
    private static final Pattern ROWGROUP_HEADING =
            Pattern.compile("<th[^>]*scope=\"rowgroup\"[^>]*>(.*?)</th>", Pattern.DOTALL);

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
    AdminAuditGroupingWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-4 (spec.md "Audit"): two rows from the same request sit in one tbody that starts
     * with one heading naming the request, and the second row keeps the class audit-same-request.
     * Sends: GET /admin/audit as ADMIN; Catalog GAME_CREATED (11:00:01) and Subscription
     * OVERRIDE_CREATED (11:00:00), both with correlation id corr-shared; Auth has nothing.
     * Expects: 200; exactly one th with scope="rowgroup", and its text holds "corr-shared"; one
     * tbody holds both GAME_CREATED and OVERRIDE_CREATED (and the heading); the tr holding
     * OVERRIDE_CREATED has the class audit-same-request, the tr holding GAME_CREATED does not.
     */
    @Test
    void audit_twoRowsSameRequest_shareOneTbodyWithOneHeading() throws Exception {
        givenSharedRequest(null, null);

        String html = page();

        List<String> headings = allMatches(ROWGROUP_HEADING, html);
        assertEquals(1, headings.size(), "one rowgroup heading for the one request: " + html);
        assertTrue(headings.get(0).contains("corr-shared"), "the heading names the id: " + headings.get(0));

        String body = tbodyHolding(html, "GAME_CREATED");
        assertTrue(body.contains("OVERRIDE_CREATED"), "both rows in the same tbody: " + body);
        assertTrue(body.contains("scope=\"rowgroup\""), "the tbody starts with the heading: " + body);

        assertTrue(rowTag(html, "OVERRIDE_CREATED").contains("audit-same-request"),
                "the second row is marked: " + rowTag(html, "OVERRIDE_CREATED"));
        assertFalse(rowTag(html, "GAME_CREATED").contains("audit-same-request"),
                "the first row of the group is not marked");
    }

    /**
     * Rule AC-4 (spec.md "Audit": "Details cell: details/summary ... Before, After (escaped
     * text)"): the before and after values are inside a details element.
     * Sends: GET /admin/audit as ADMIN; the same two rows, the older one with beforeJson
     * {"tier":"BEFORE-MARK"} and afterJson {"tier":"AFTER-MARK"}.
     * Expects: 200; one details element holds both BEFORE-MARK and AFTER-MARK and a summary
     * "Details"; no "<code" outside a details element holds either mark.
     */
    @Test
    void audit_beforeAndAfter_areInsideDetails() throws Exception {
        givenSharedRequest("{\"tier\":\"BEFORE-MARK\"}", "{\"tier\":\"AFTER-MARK\"}");

        String html = page();

        String holding = null;
        for (String details : allMatches(DETAILS, html)) {
            if (details.contains("BEFORE-MARK")) {
                holding = details;
            }
        }
        assertTrue(holding != null, "a details element holds the before value: " + html);
        assertTrue(holding.contains("AFTER-MARK"), "the same details element holds the after value: " + holding);
        assertTrue(Pattern.compile("<summary[^>]*>\\s*Details\\s*</summary>").matcher(holding).find(),
                "the details element has the summary Details: " + holding);

        // Outside every details element, neither value is shown.
        String outside = DETAILS.matcher(html).replaceAll("");
        assertFalse(outside.contains("BEFORE-MARK"), "the before value only inside details");
        assertFalse(outside.contains("AFTER-MARK"), "the after value only inside details");
    }

    /**
     * Rule AC-4 (spec.md: "a group of 2+ rows starts with" the heading; "Model gains groups; rows
     * stays"): rows from different requests get no rowgroup heading, and the model has both lists.
     * Sends: GET /admin/audit as ADMIN; Auth ACCOUNT_LOCKED (corr-auth), Catalog GAME_CREATED
     * (corr-catalog), Subscription nothing.
     * Expects: 200; no scope="rowgroup"; the model has the attributes groups and rows; the two rows
     * are in different tbody elements.
     */
    @Test
    void audit_rowsFromDifferentRequests_haveNoGroupHeading() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(3L, "2026-12-07T10:00:00Z", "ACCOUNT_LOCKED", "corr-auth", null, null)));
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(8L, "2026-12-07T11:00:00Z", "GAME_CREATED", "corr-catalog", null, null)));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());

        String html = mockMvc.perform(get("/admin/audit").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("groups", "rows"))
                .andReturn().getResponse().getContentAsString();

        assertFalse(html.contains("scope=\"rowgroup\""), "no heading for single-row groups: " + html);
        assertFalse(tbodyHolding(html, "GAME_CREATED").contains("ACCOUNT_LOCKED"),
                "rows from different requests are in different tbody elements");
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Makes the clients answer for an ADMIN: Catalog GAME_CREATED at 11:00:01 and Subscription
     * OVERRIDE_CREATED at 11:00:00 (with the given before and after values), both with correlation
     * id corr-shared; Auth has nothing.
     */
    private void givenSharedRequest(String beforeJson, String afterJson) {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf());
        when(catalogClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(8L, "2026-12-07T11:00:01Z", "GAME_CREATED", "corr-shared", null, null)));
        when(subscriptionClient.adminAudit(eq("T"), anyInt())).thenReturn(pageOf(
                entry(5L, "2026-12-07T11:00:00Z", "OVERRIDE_CREATED", "corr-shared", beforeJson, afterJson)));
    }

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /** Sends GET /admin/audit with gf_token=T as a browser would, expects 200 and returns the HTML. */
    private String page() throws Exception {
        return mockMvc.perform(get("/admin/audit").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return the first group of every match of the pattern in the text, in order */
    private static List<String> allMatches(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }

    /** @return the inside of the tbody element holding the text; fails when none does */
    private static String tbodyHolding(String html, String text) {
        for (String body : allMatches(TBODY, html)) {
            if (body.contains(text)) {
                return body;
            }
        }
        throw new AssertionError("no tbody holds " + text + ": " + html);
    }

    /** @return the opening {@code <tr ...>} tag of the table row holding the text */
    private static String rowTag(String html, String text) {
        int at = html.indexOf(">" + text + "<");
        assertTrue(at >= 0, "no cell with the text " + text + ": " + html);
        int start = html.lastIndexOf("<tr", at);
        assertTrue(start >= 0, "no table row before " + text);
        int end = html.indexOf(">", start);
        return html.substring(start, end + 1);
    }

    /**
     * @param id            the entry's id in its service
     * @param occurredAt    when it happened (ISO-8601, UTC)
     * @param action        the action name
     * @param correlationId the request id, or null
     * @param beforeJson    the value before, or null
     * @param afterJson     the value after, or null
     * @return an audit entry by administrator 1 on game 7, outcome SUCCESS
     */
    private static AuditEntry entry(Long id, String occurredAt, String action, String correlationId,
                                    String beforeJson, String afterJson) {
        return new AuditEntry(id, Instant.parse(occurredAt), 1L, "ADMIN", action, "GAME", "7", "SUCCESS",
                "172.18.0.1", correlationId, beforeJson, afterJson);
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
}
