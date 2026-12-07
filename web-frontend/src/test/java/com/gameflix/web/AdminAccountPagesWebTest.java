package com.gameflix.web;

import com.gameflix.web.dto.AccountOverride;
import com.gameflix.web.dto.ActiveSession;
import com.gameflix.web.dto.AdminAccount;
import com.gameflix.web.dto.AdminSubscriptionView;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.Invoice;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The administrator's account pages: search, one account combining Auth and Subscription data,
 * and the Change region, Unlock, Cancel subscription and Create override forms (run
 * 21-admin-accounts, spec.md AC-4 and the web-frontend contract; idea.md "Behavior" (pages) and
 * "Constraints"; docs/SPEC-R2.md section 8.3; REQ-ADM-004 to 006, 017 to 023).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link AdminAccountPageController}, the
 * error advice (which adds {@code signedIn}, {@code currentProfile} and {@code isAdmin} to every
 * page), the profile check, the interceptors (including {@link AdminInterceptor}, which turns
 * every non-administrator away) and Thymeleaf, with Mockito stand-ins for the three service
 * clients. It sends requests through MockMvc and reads the HTML. No server, network or service.
 */
// @WebMvcTest(AdminAccountPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AdminAccountPageController.class)
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AdminAccountPagesWebTest {

    // Reads the JSON body of a hand-made exception, as RestClient would for a real one.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // The notice shown when the Subscription Service cannot be reached (spec.md "Templates").
    private static final String UNAVAILABLE = "Subscription details are not available right now.";

    // The seeded administrator and an ordinary user, as GET /api/users/me describes them.
    private static final UserProfile ADMIN = new UserProfile(1L, "admin", "admin@gameflix.test", "ADMIN", "US",
            false, null, 0);
    private static final UserProfile USER = new UserProfile(12L, "debra_s", "debra@example.test", "USER", "US",
            false, null, 1);

    // The example account of idea.md, as Auth's admin API describes it: active, and locked.
    private static final Instant CREATED_AT = Instant.parse("2026-09-01T10:00:00Z");
    private static final AdminAccount DEBRA = new AdminAccount(12L, "debra_s", "debra@example.test", "US", "USER",
            "ACTIVE", 1L, null, CREATED_AT);
    private static final AdminAccount DEBRA_LOCKED = new AdminAccount(12L, "debra_s", "debra@example.test", "US",
            "USER", "LOCKED", 1L, Instant.parse("2099-01-01T00:00:00Z"), CREATED_AT);

    // One invoice, one active session and one override, as the Subscription Service returns them.
    private static final Invoice INVOICE = new Invoice(3L, "INITIAL", new BigDecimal("9.99"), "USD", "PAID",
            Instant.parse("2026-11-08T12:00:00Z"));
    private static final ActiveSession SESSION = new ActiveSession(4L, 9L, "Frost Harbor",
            Instant.parse("2026-12-08T11:00:00Z"), Instant.parse("2026-12-08T11:59:00Z"), 20L, "Browser");
    private static final AccountOverride OVERRIDE = new AccountOverride(70L, 12L, 9L, "Goodwill after outage",
            Instant.parse("2026-12-20T00:00:00Z"), 1L, Instant.parse("2026-12-08T12:00:00Z"));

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
    AdminAccountPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ who may see the pages

    /**
     * Rule AC-4 (SPEC-R2 8.3): the account pages are the 404 page for an ordinary user, and no
     * admin data is fetched.
     * Sends: GET /admin/accounts?query=debra and GET /admin/accounts/12 with a USER token.
     * Expects: 404 for each with "We could not find that page."; no admin client call.
     */
    @Test
    void accountPages_forUser_are404() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        for (String path : List.of("/admin/accounts?query=debra", "/admin/accounts/12")) {
            String html = mockMvc.perform(get(path).cookie(token()).accept(MediaType.TEXT_HTML))
                    .andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertTrue(html.contains("We could not find that page."), "the 404 page for " + path + ": " + html);
        }

        verify(authClient, never()).adminSearchAccounts(anyString(), anyString());
        verify(authClient, never()).adminGetAccount(anyString(), anyLong());
        verify(subscriptionClient, never()).adminAccountView(anyString(), anyLong());
    }

    /**
     * Rule AC-4 (SPEC-R2 8.3): every account form post is the 404 page for an ordinary user and
     * changes nothing.
     * Sends: POST region, unlock, cancel (confirm yes) and overrides for account 12 with a USER token.
     * Expects: 404 for each; no admin client call.
     */
    @Test
    void accountPosts_forUser_are404AndChangeNothing() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        mockMvc.perform(post("/admin/accounts/12/region").cookie(token()).param("region", "UK"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/accounts/12/unlock").cookie(token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/accounts/12/cancel").cookie(token()).param("confirm", "yes"))
                .andExpect(status().isNotFound());
        mockMvc.perform(overridePost("2026-12-20T00:00"))
                .andExpect(status().isNotFound());

        verify(authClient, never()).adminChangeRegion(anyString(), anyLong(), anyString());
        verify(authClient, never()).adminUnlock(anyString(), anyLong());
        verify(subscriptionClient, never()).adminCancelSubscription(anyString(), anyLong());
        verify(subscriptionClient, never()).adminCreateOverride(anyString(), anyLong(), anyLong(), anyString(),
                any());
    }

    /**
     * Rule (AdminInterceptor, run 20): a visitor who is not signed in is sent to sign in.
     * Sends: GET /admin/accounts with no cookie.
     * Expects: a redirect to /login.
     */
    @Test
    void accounts_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(get("/admin/accounts").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    // ------------------------------------------------------------------ search

    /**
     * Rule AC-4 (spec.md "Templates"): without a query the page shows the labelled search field
     * and asks Auth nothing.
     * Sends: GET /admin/accounts with an ADMIN token.
     * Expects: 200; an input named query with a label; landmarks; no "<script";
     * adminSearchAccounts never called.
     */
    @Test
    void accounts_withoutQuery_showsTheSearchField() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        String html = page("/admin/accounts");

        assertLabelled(html, "query");
        assertLandmarks(html);
        verify(authClient, never()).adminSearchAccounts(anyString(), anyString());
    }

    /**
     * Rule AC-4 (idea.md "Behavior", pages): an administrator searches and sees each account's
     * username linking to its page, its email, region and status.
     * Sends: GET /admin/accounts?query=debra with an ADMIN token; adminSearchAccounts("T", "debra")
     * returns debra_s (12).
     * Expects: 200; "debra_s" with href="/admin/accounts/12"; the email, "US" and "ACTIVE";
     * landmarks; no "<script".
     */
    @Test
    void accounts_search_listsAccountsWithLinks() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminSearchAccounts("T", "debra")).thenReturn(List.of(DEBRA));

        String html = page("/admin/accounts?query=debra");

        assertTrue(html.contains("debra_s"), "username missing: " + html);
        assertTrue(html.contains("href=\"/admin/accounts/12\""), "link to the account missing");
        assertTrue(html.contains("debra@example.test"), "email missing");
        assertTrue(html.contains("ACTIVE"), "status missing");
        assertLandmarks(html);
    }

    /**
     * Rule AC-1 shown on the page (spec.md contract: queryError): a one-character query shows
     * Auth's 400 message.
     * Sends: GET /admin/accounts?query=d with an ADMIN token; adminSearchAccounts("T", "d") throws
     * 400 {"message":"Enter at least 2 characters"}.
     * Expects: 200; the page contains "Enter at least 2 characters".
     */
    @Test
    void accounts_oneCharacter_showsTheMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminSearchAccounts("T", "d"))
                .thenThrow(clientError(HttpStatus.BAD_REQUEST, "{\"message\":\"Enter at least 2 characters\"}"));

        String html = page("/admin/accounts?query=d");

        assertTrue(html.contains("Enter at least 2 characters"), "the 400 message: " + html);
    }

    // ------------------------------------------------------------------ one account

    /**
     * Rule AC-4 (spec.md "Templates"): the account page combines Auth's account with Subscription's
     * view: details, a region form with a labelled select, Unlock (the account is LOCKED), the
     * invoices, active sessions and overrides, Cancel with a confirmation box (the subscription is
     * ACTIVE), and the Create override form with labelled game id, reason and expiry fields.
     * Sends: GET /admin/accounts/12 with an ADMIN token; adminGetAccount returns debra_s LOCKED;
     * adminAccountView returns an ACTIVE subscription, one invoice, one session, one override.
     * Expects: 200; username and email; a POST form to /admin/accounts/12/region with a labelled
     * select named region; a form to /admin/accounts/12/unlock; the plan name, the invoice amount
     * "9.99", the session's "Frost Harbor", the override's "Goodwill after outage"; a form to
     * /admin/accounts/12/cancel with a checkbox named confirm; a form to /admin/accounts/12/overrides
     * with labelled gameId, reason and expiresAt; landmarks; no "<script".
     */
    @Test
    void accountPage_combinesBothServices() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 12L)).thenReturn(DEBRA_LOCKED);
        when(subscriptionClient.adminAccountView("T", 12L)).thenReturn(view(subscription("ACTIVE")));

        String html = page("/admin/accounts/12");

        assertTrue(html.contains("debra_s"), "username missing: " + html);
        assertTrue(html.contains("debra@example.test"), "email missing");
        assertTrue(html.contains("action=\"/admin/accounts/12/region\""), "region form missing");
        assertLabelled(html, "region");
        assertTrue(html.contains("action=\"/admin/accounts/12/unlock\""), "Unlock form missing for a LOCKED account");
        assertTrue(html.contains("Standard"), "plan name missing");
        assertTrue(html.contains("9.99"), "invoice amount missing");
        assertTrue(html.contains("Frost Harbor"), "active session missing");
        assertTrue(html.contains("Goodwill after outage"), "override missing");
        assertTrue(html.contains("action=\"/admin/accounts/12/cancel\""), "Cancel form missing for ACTIVE");
        assertTrue(Pattern.compile("<input[^>]*type=\"checkbox\"[^>]*name=\"confirm\""
                        + "|<input[^>]*name=\"confirm\"[^>]*type=\"checkbox\"").matcher(html).find(),
                "the Cancel form needs a confirmation checkbox named confirm");
        assertTrue(html.contains("action=\"/admin/accounts/12/overrides\""), "Create override form missing");
        assertLabelled(html, "gameId");
        assertLabelled(html, "reason");
        assertLabelled(html, "expiresAt");
        assertTrue(html.toLowerCase().contains("method=\"post\""), "the forms are POST forms");
        assertLandmarks(html);
    }

    /**
     * Rule (spec.md "Templates": Unlock only when LOCKED; Cancel only when ACTIVE).
     * Sends: GET /admin/accounts/12 with an ADMIN token; the account is ACTIVE and the
     * subscription CANCELED.
     * Expects: 200; no form to /admin/accounts/12/unlock; no form to /admin/accounts/12/cancel.
     */
    @Test
    void accountPage_activeAccountAndCanceledPlan_hasNoUnlockOrCancel() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 12L)).thenReturn(DEBRA);
        when(subscriptionClient.adminAccountView("T", 12L)).thenReturn(view(subscription("CANCELED")));

        String html = page("/admin/accounts/12");

        assertFalse(html.contains("action=\"/admin/accounts/12/unlock\""), "no Unlock for an ACTIVE account");
        assertFalse(html.contains("action=\"/admin/accounts/12/cancel\""), "no Cancel for a CANCELED subscription");
    }

    /**
     * Rule AC-4 (idea.md "Constraints"): with the Subscription Service unreachable, the account
     * page still shows Auth's data with a plain notice.
     * Sends: GET /admin/accounts/12 with an ADMIN token; adminAccountView throws
     * ResourceAccessException.
     * Expects: 200; "debra_s" and the email; "Subscription details are not available right now.";
     * landmarks; no "<script".
     */
    @Test
    void accountPage_subscriptionUnreachable_showsAuthDataAndNotice() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 12L)).thenReturn(DEBRA);
        when(subscriptionClient.adminAccountView("T", 12L)).thenThrow(new ResourceAccessException("down"));

        String html = page("/admin/accounts/12");

        assertTrue(html.contains("debra_s"), "Auth data still shown: " + html);
        assertTrue(html.contains("debra@example.test"), "email still shown");
        assertTrue(html.contains(UNAVAILABLE), "the notice is shown");
        assertLandmarks(html);
    }

    // ------------------------------------------------------------------ the forms

    /**
     * Rule (spec.md contract): Change region posts to Auth and returns to the account page.
     * Sends: POST /admin/accounts/12/region with region UK and an ADMIN token.
     * Expects: a redirect to /admin/accounts/12?regionChanged; adminChangeRegion("T", 12, "UK").
     */
    @Test
    void changeRegion_redirectsBack() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/accounts/12/region").cookie(token()).param("region", "UK"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?regionChanged"));

        verify(authClient).adminChangeRegion("T", 12L, "UK");
    }

    /**
     * Rule (spec.md contract): a region Auth refuses (400) returns with ?regionError.
     * Sends: POST /admin/accounts/12/region with region XX; adminChangeRegion throws 400.
     * Expects: a redirect to /admin/accounts/12?regionError.
     */
    @Test
    void changeRegion_refused_redirectsWithError() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        doThrow(clientError(HttpStatus.BAD_REQUEST,
                "{\"message\":\"Invalid input\",\"errors\":{\"region\":\"must be US, EU or UK\"}}"))
                .when(authClient).adminChangeRegion("T", 12L, "XX");

        mockMvc.perform(post("/admin/accounts/12/region").cookie(token()).param("region", "XX"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?regionError"));
    }

    /**
     * Rule (spec.md contract): Unlock posts to Auth and returns to the account page.
     * Sends: POST /admin/accounts/12/unlock with an ADMIN token.
     * Expects: a redirect to /admin/accounts/12?unlocked; adminUnlock("T", 12).
     */
    @Test
    void unlock_redirectsBack() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/accounts/12/unlock").cookie(token()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?unlocked"));

        verify(authClient).adminUnlock("T", 12L);
    }

    /**
     * Rule (spec.md contract): Cancel subscription needs the confirmation box.
     * Sends: POST /admin/accounts/12/cancel with an ADMIN token and no "confirm".
     * Expects: a redirect to /admin/accounts/12?cancelNeedsConfirm; adminCancelSubscription never called.
     */
    @Test
    void cancel_withoutConfirmation_changesNothing() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/accounts/12/cancel").cookie(token()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?cancelNeedsConfirm"));

        verify(subscriptionClient, never()).adminCancelSubscription(anyString(), anyLong());
    }

    /**
     * Rule (spec.md contract): a confirmed cancel posts to Subscription and returns to the page.
     * Sends: POST /admin/accounts/12/cancel with confirm=yes and an ADMIN token.
     * Expects: a redirect to /admin/accounts/12?canceled; adminCancelSubscription("T", 12).
     */
    @Test
    void cancel_confirmed_redirectsBack() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/accounts/12/cancel").cookie(token()).param("confirm", "yes"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?canceled"));

        verify(subscriptionClient).adminCancelSubscription("T", 12L);
    }

    /**
     * Rule AC-2 shown on the page (SPEC-R2 7.3): a subscription that is not ACTIVE cannot be
     * canceled; Subscription's 409 returns with ?cancelError.
     * Sends: POST /admin/accounts/12/cancel with confirm=yes; adminCancelSubscription throws 409.
     * Expects: a redirect to /admin/accounts/12?cancelError.
     */
    @Test
    void cancel_conflict_redirectsWithError() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        doThrow(clientError(HttpStatus.CONFLICT, "{\"message\":\"Only an active subscription can be canceled\"}"))
                .when(subscriptionClient).adminCancelSubscription("T", 12L);

        mockMvc.perform(post("/admin/accounts/12/cancel").cookie(token()).param("confirm", "yes"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?cancelError"));
    }

    /**
     * Rule (SPEC-R2 8.1; run 21 review): only "cannot be reached" counts as unavailable. A 401 from
     * Subscription is an expired sign-in like anywhere else.
     * Sends: GET /admin/accounts/12 with an ADMIN token; adminAccountView throws 401.
     * Expects: a redirect to /login?expired (not the "not available" notice).
     */
    @Test
    void accountPage_subscriptionSays401_signsOut() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 12L)).thenReturn(DEBRA);
        when(subscriptionClient.adminAccountView("T", 12L)).thenThrow(clientError(HttpStatus.UNAUTHORIZED, "{}"));

        mockMvc.perform(get("/admin/accounts/12").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?expired"));
    }

    /**
     * Rule (spec.md contract): an unknown account is the ordinary 404 page.
     * Sends: GET /admin/accounts/99 with an ADMIN token; adminGetAccount throws 404.
     * Expects: 404 with "We could not find that page."
     */
    @Test
    void accountPage_unknownAccount_is404() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 99L)).thenThrow(clientError(HttpStatus.NOT_FOUND,
                "{\"message\":\"Account not found\"}"));

        String html = mockMvc.perform(get("/admin/accounts/99").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("We could not find that page."), "the 404 page: " + html);
    }

    /**
     * Rule (run 21 review): an override is only created for an account Auth knows, because an id
     * nobody has yet would go to whoever registers with it later.
     * Sends: POST /admin/accounts/12/overrides with an ADMIN token; adminGetAccount(12) throws 404.
     * Expects: 404; adminCreateOverride never called.
     */
    @Test
    void createOverride_unknownAccount_createsNothing() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(authClient.adminGetAccount("T", 12L)).thenThrow(clientError(HttpStatus.NOT_FOUND,
                "{\"message\":\"Account not found\"}"));

        mockMvc.perform(overridePost("2026-12-20T00:00")).andExpect(status().isNotFound());

        verify(subscriptionClient, never()).adminCreateOverride(anyString(), anyLong(), anyLong(), anyString(), any());
    }

    /**
     * Rule AC-5 (run 19 review item 8: the expiry is the UTC moment typed): the expiry field
     * "2026-12-20T00:00" is read as 2026-12-20T00:00:00Z.
     * Sends: POST /admin/accounts/12/overrides with gameId 9, reason "Goodwill after outage",
     * expiresAt "2026-12-20T00:00" and an ADMIN token.
     * Expects: a redirect to /admin/accounts/12?overrideCreated;
     * adminCreateOverride("T", 12, 9, "Goodwill after outage", 2026-12-20T00:00:00Z).
     */
    @Test
    void createOverride_readsTheExpiryAsUtc() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(overridePost("2026-12-20T00:00"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?overrideCreated"));

        verify(subscriptionClient).adminCreateOverride("T", 12L, 9L, "Goodwill after outage",
                Instant.parse("2026-12-20T00:00:00Z"));
    }

    /**
     * Rule (spec.md contract): a malformed expiry returns with ?overrideError and sends nothing.
     * Sends: POST /admin/accounts/12/overrides with expiresAt "next week" and an ADMIN token.
     * Expects: a redirect to /admin/accounts/12?overrideError; adminCreateOverride never called.
     */
    @Test
    void createOverride_malformedExpiry_redirectsWithError() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(overridePost("next week"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?overrideError"));

        verify(subscriptionClient, never()).adminCreateOverride(anyString(), anyLong(), anyLong(), anyString(),
                any());
    }

    /**
     * Rule AC-2 shown on the page: Subscription's 400 (for example a past expiry) returns with
     * ?overrideError.
     * Sends: POST /admin/accounts/12/overrides with expiresAt "2020-01-01T00:00";
     * adminCreateOverride throws 400 {"message":"The override must expire in the future"}.
     * Expects: a redirect to /admin/accounts/12?overrideError.
     */
    @Test
    void createOverride_refused_redirectsWithError() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        doThrow(clientError(HttpStatus.BAD_REQUEST, "{\"message\":\"The override must expire in the future\"}"))
                .when(subscriptionClient).adminCreateOverride("T", 12L, 9L, "Goodwill after outage",
                        Instant.parse("2020-01-01T00:00:00Z"));

        mockMvc.perform(overridePost("2020-01-01T00:00"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/accounts/12?overrideError"));
    }

    // ------------------------------------------------------------------ helpers

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /**
     * @param expiresAt the expiry field as typed
     * @return POST /admin/accounts/12/overrides with gf_token=T, game 9 and the example reason
     */
    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder overridePost(
            String expiresAt) {
        return post("/admin/accounts/12/overrides").cookie(token())
                .param("gameId", "9")
                .param("reason", "Goodwill after outage")
                .param("expiresAt", expiresAt);
    }

    /** @return subscription 55 on the Standard plan (tier 2, monthly, USD) with the given status */
    private static CurrentSubscription subscription(String status) {
        return new CurrentSubscription(55L, "Standard", 2, status, "MONTHLY", "USD",
                Instant.parse("2027-01-08T12:00:00Z"), 2, true, null, null, "VALID", null);
    }

    /** @return the account view with the given subscription, one invoice, one session and one override */
    private static AdminSubscriptionView view(CurrentSubscription subscription) {
        return new AdminSubscriptionView(subscription, List.of(INVOICE), List.of(SESSION), List.of(OVERRIDE));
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
     * Builds the exception RestClient throws for a 4xx with the given JSON body. A hand-made
     * exception has no body reader, so one is set (as in AdminPagesWebTest.clientError).
     */
    private static HttpClientErrorException clientError(HttpStatus status, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException error = HttpClientErrorException.create(status, status.getReasonPhrase(),
                headers, json.getBytes(UTF_8), UTF_8);
        error.setBodyConvertFunction(type -> JSON.readValue(json, type.toClass()));
        return error;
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
