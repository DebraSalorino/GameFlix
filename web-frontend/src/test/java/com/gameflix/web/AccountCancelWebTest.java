package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.Invoice;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered cancellation and account pages of run 15-subscription-states (spec.md AC-5;
 * idea.md Behavior "Account page"; docs/SPEC-R2.md section 8.2): the confirmation page
 * {@code cancel-confirm} and the account page's Plan section and Billing history.
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the account page controller, the error
 * advice, the profile check, both interceptors and their registration, and Thymeleaf, with
 * Mockito stand-ins for the three service clients. It sends GET requests through MockMvc and reads
 * the HTML. No server, network or service.
 */
// @WebMvcTest(AccountPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AccountPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AccountCancelWebTest {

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
    AccountCancelWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 15, AC-5 (idea.md: "You keep access until Dec 31, 2026."). Rule: the confirmation step
     * names the plan and the last day of access (UTC), and is a plain POST form, no JavaScript.
     * Sends: GET /account/cancel with gf_token=T; the current subscription is ACTIVE Premium with
     * periodEnd 2026-12-31T12:00:00Z.
     * Expects: 200; "Cancel your Premium plan?"; "You keep access until Dec 31, 2026."; a POST
     * form to /account/cancel with a "Cancel my plan" button; a "Keep my plan" link; header, main,
     * footer; no "<script".
     */
    @Test
    void cancelConfirm_rendersAccessDateAndForm() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountCancelPagesTest.active()));

        String html = page("/account/cancel");

        assertTrue(html.contains("Cancel your Premium plan?"), "heading missing: " + html);
        assertTrue(html.contains("You keep access until Dec 31, 2026."), "access date missing: " + html);
        assertTrue(html.contains("action=\"/account/cancel\""), "form to /account/cancel missing");
        assertTrue(html.toLowerCase().contains("method=\"post\""), "the cancel form must be a POST");
        assertTrue(html.contains("Cancel my plan"), "\"Cancel my plan\" button missing");
        assertTrue(html.contains("Keep my plan"), "\"Keep my plan\" link missing");
        assertLandmarks(html);
    }

    /**
     * Run 15, AC-5. Rule (SPEC-R2 8.2): the Plan section shows the status, "Access until" and,
     * for an ACTIVE plan, a Cancel link to the confirmation step.
     * Sends: GET /account with gf_token=T; ACTIVE Premium ending 2026-12-31; no sessions, no invoices.
     * Expects: 200; "ACTIVE"; a link href="/account/cancel".
     */
    @Test
    void account_active_showsCancelLink() throws Exception {
        givenAccount(AccountCancelPagesTest.active(), List.of());

        String html = page("/account");

        assertTrue(html.contains("ACTIVE"), "status missing");
        assertTrue(html.contains("href=\"/account/cancel\""), "Cancel link missing for an ACTIVE plan: " + html);
    }

    /**
     * Run 15, AC-5. Rule (contract): a CANCELED plan shows its status and "Access until", and
     * no Cancel link (only ACTIVE can be canceled).
     * Sends: GET /account with gf_token=T; CANCELED Premium ending 2026-12-31; no invoices.
     * Expects: 200; "CANCELED"; "Access until"; no link href="/account/cancel".
     */
    @Test
    void account_canceled_showsAccessUntil_andNoCancelLink() throws Exception {
        givenAccount(AccountCancelPagesTest.canceled(), List.of());

        String html = page("/account");

        assertTrue(html.contains("CANCELED"), "status missing: " + html);
        assertTrue(html.contains("Access until"), "\"Access until\" missing: " + html);
        assertFalse(html.contains("href=\"/account/cancel\""), "a CANCELED plan must not offer Cancel");
    }

    /**
     * Run 15, AC-5. Rule (SPEC-R2 8.2): the Billing history table lists the invoices.
     * Sends: GET /account with gf_token=T; one INITIAL invoice of 14.99 EUR, PAID, on Dec 8.
     * Expects: 200; "Billing history"; a table with a caption; a row with "INITIAL", "14.99",
     * "EUR" and "PAID".
     */
    @Test
    void account_billingHistory_listsInvoices() throws Exception {
        Invoice initial = new Invoice(1L, "INITIAL", new BigDecimal("14.99"), "EUR", "PAID",
                Instant.parse("2026-12-08T12:00:00Z"));
        givenAccount(AccountCancelPagesTest.active(), List.of(initial));

        String html = page("/account");

        assertTrue(html.contains("Billing history"), "Billing history section missing");
        int table = html.indexOf("<table", html.indexOf("Billing history"));
        assertTrue(table >= 0, "Billing history table missing: " + html);
        String billing = html.substring(table, html.indexOf("</table>", table));
        assertTrue(billing.contains("<caption"), "the table needs a caption");
        assertTrue(billing.contains("INITIAL"), "kind missing");
        assertTrue(billing.contains("14.99"), "amount missing");
        assertTrue(billing.contains("EUR"), "currency missing");
        assertTrue(billing.contains("PAID"), "outcome missing");
        assertFalse(html.contains("No invoices yet."), "empty state shown although there is an invoice");
    }

    /**
     * Run 15, AC-5. EDGE CASE. Rule (contract): with no invoices the Billing history shows the
     * empty state.
     * Sends: GET /account with gf_token=T; ACTIVE plan; no invoices.
     * Expects: 200; "Billing history"; "No invoices yet."
     */
    @Test
    void account_noInvoices_showsEmptyState() throws Exception {
        givenAccount(AccountCancelPagesTest.active(), List.of());

        String html = page("/account");

        assertTrue(html.contains("Billing history"), "Billing history section missing");
        assertTrue(html.contains("No invoices yet."), "empty state missing: " + html);
    }

    /**
     * Run 23-data-export, AC-5 (idea.md "Behavior", page; spec.md "Templates"). Rule: the account
     * page's "Your data" section offers "Download my data" as a POST form to /account/export.
     * Sends: GET /account with gf_token=T; ACTIVE plan; no invoices.
     * Expects: 200; a form with action="/account/export" and method post; "Download my data".
     */
    @Test
    void account_offersDownloadMyData() throws Exception {
        givenAccount(AccountCancelPagesTest.active(), List.of());

        String html = page("/account");

        int form = html.indexOf("action=\"/account/export\"");
        assertTrue(form >= 0, "form to /account/export missing: " + html);
        String formTag = html.substring(html.lastIndexOf("<form", form), html.indexOf(">", form) + 1);
        assertTrue(formTag.toLowerCase().contains("method=\"post\""), "the export form must be a POST: " + formTag);
        assertTrue(html.contains("Download my data"), "\"Download my data\" button missing");
    }

    /**
     * Run 24-account-deletion, AC-5 (spec.md "Templates": account.html links to /account/delete).
     * Rule: the account page offers the way to delete the account.
     * Sends: GET /account with gf_token=T; ACTIVE plan; no invoices.
     * Expects: 200; a link href="/account/delete".
     */
    @Test
    void account_linksToDeleteAccount() throws Exception {
        givenAccount(AccountCancelPagesTest.active(), List.of());

        String html = page("/account");

        assertTrue(html.contains("href=\"/account/delete\""), "link to /account/delete missing: " + html);
    }

    /**
     * Run 24-account-deletion, AC-5 (idea.md "Behavior", pages: /account/recover is linked from
     * the login page).
     * Rule: the sign-in page links to the recovery page.
     * Sends: GET /login with no cookie.
     * Expects: 200; a link href="/account/recover".
     */
    @Test
    void login_linksToAccountRecovery() throws Exception {
        String html = publicPage("/login");

        assertTrue(html.contains("href=\"/account/recover\""), "link to /account/recover missing: " + html);
    }

    /**
     * Run 24-account-deletion, AC-5 (spec.md "Templates": login.html shows the restored message
     * for ?recovered).
     * Rule: after a successful recovery the sign-in page says the account is back.
     * Sends: GET /login?recovered with no cookie; then GET /login.
     * Expects: the first page contains "Your account has been restored. Sign in to continue.";
     * the plain sign-in page does not.
     */
    @Test
    void login_recovered_showsRestoredMessage() throws Exception {
        String restored = "Your account has been restored. Sign in to continue.";

        assertTrue(publicPage("/login?recovered").contains(restored), "restored message missing");
        assertFalse(publicPage("/login").contains(restored), "message shown without ?recovered");
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs what GET /account reads: /me, the current subscription, no sessions, these invoices. */
    private void givenAccount(CurrentSubscription subscription, List<Invoice> invoices) {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription));
        when(subscriptionClient.listSessions("T")).thenReturn(List.of());
        when(subscriptionClient.listInvoices("T")).thenReturn(invoices);
    }

    /**
     * @param path the page to GET with gf_token=T
     * @return the HTML, with Thymeleaf's escaped apostrophes turned back into '
     */
    private String page(String path) throws Exception {
        String html = mockMvc.perform(get(path)
                        .cookie(new Cookie("gf_token", "T"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return html.replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
    }

    /**
     * @param path the public page to GET without a cookie
     * @return the HTML
     */
    private String publicPage(String path) throws Exception {
        return mockMvc.perform(get(path).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the cancel page");
    }
}
