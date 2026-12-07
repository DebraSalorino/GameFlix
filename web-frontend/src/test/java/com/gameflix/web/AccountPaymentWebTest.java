package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered payment page and account-page switch of run 16-renewal-and-grace (spec.md
 * contract, Templates; AC-5; docs/SPEC-R2.md section 8.2): {@code payment.html} with simulated Pay
 * and Decline, and the account page's "Simulation only: make my next payment fail" checkbox.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link AccountCancelWebTest}. It starts
 * the account page controller, the error advice, the profile check, both interceptors and their
 * registration, and Thymeleaf, with Mockito stand-ins for the three service clients. No server,
 * network or service.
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
class AccountPaymentWebTest {

    private static final String SWITCH_LABEL = "Simulation only: make my next payment fail";

    // Any <input ...> tag, and any <form ...> ... </form> block, of the rendered HTML.
    private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern FORM_BLOCK = Pattern.compile("<form\\b[^>]*>.*?</form>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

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
    AccountPaymentWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 16, AC-5. Rule (contract, payment.html): "Update payment", the plan and status, one POST
     * form to /account/payment for Pay (outcome PAID) and one for Decline (outcome DECLINED), the
     * "Simulation only" note; header, main, footer; no JavaScript.
     * Sends: GET /account/payment with gf_token=T; the current subscription is GRACE Premium.
     * Expects: 200; "Update payment"; "Premium"; "GRACE"; at least two POST forms to
     * /account/payment, one with a hidden outcome=PAID, one with a hidden outcome=DECLINED;
     * "Simulation only"; landmarks; no "<script".
     */
    @Test
    void paymentPage_rendersPayAndDeclineForms() throws Exception {
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountPaymentPagesTest.grace()));

        String html = page("/account/payment");

        assertTrue(html.contains("Update payment"), "heading missing: " + html);
        assertTrue(html.contains("Premium"), "plan name missing");
        assertTrue(html.contains("GRACE"), "status missing");
        assertTrue(html.contains("Simulation only"), "\"Simulation only\" note missing");

        List<String> paymentForms = new ArrayList<>();
        for (String form : forms(html)) {
            String openTag = form.substring(0, form.indexOf('>') + 1).toLowerCase();
            if (openTag.contains("action=\"/account/payment\"") && openTag.contains("method=\"post\"")) {
                paymentForms.add(form);
            }
        }
        assertEquals(2, paymentForms.size(), "expected one Pay and one Decline POST form: " + html);
        assertTrue(hasHiddenOutcome(paymentForms, "PAID"), "Pay form with hidden outcome PAID missing: " + html);
        assertTrue(hasHiddenOutcome(paymentForms, "DECLINED"), "Decline form with hidden outcome DECLINED missing");
        assertLandmarks(html);
    }

    /**
     * Run 16, AC-5. Rule (contract, account.html): a labelled checkbox "Simulation only: make my
     * next payment fail" (a label whose "for" names the input's id) in a POST form to
     * /account/payment-method, ticked when the payment method is FAILING.
     * Sends: GET /account with gf_token=T; the current subscription is ACTIVE with method FAILING.
     * Expects: 200; the label text; a checkbox named "failing" with that id, checked; the form
     * posts to /account/payment-method.
     */
    @Test
    void account_methodFailing_switchIsChecked() throws Exception {
        CurrentSubscription failing = new CurrentSubscription(7L, "Premium", 2, "ACTIVE", "MONTHLY", "EUR",
                AccountCancelPagesTest.active().periodEnd(), 2, true, null, null, "FAILING", null);
        givenAccount(failing);

        String html = page("/account");

        String checkbox = switchCheckbox(html);
        assertTrue(checkbox.toLowerCase().contains("checked"), "switch must be ticked for FAILING: " + checkbox);
        assertTrue(checkbox.contains("name=\"failing\""), "the checkbox must be named \"failing\": " + checkbox);
        assertTrue(html.contains("action=\"/account/payment-method\""), "form to /account/payment-method missing");
    }

    /**
     * Run 16, AC-5. Rule (contract): the switch is not ticked when the method is OK.
     * Sends: GET /account with gf_token=T; the current subscription is ACTIVE with method OK.
     * Expects: 200; the labelled checkbox is present and not checked.
     */
    @Test
    void account_methodOk_switchIsNotChecked() throws Exception {
        givenAccount(AccountCancelPagesTest.active());

        String html = page("/account");

        String checkbox = switchCheckbox(html);
        assertFalse(checkbox.toLowerCase().contains("checked"), "switch must not be ticked for OK: " + checkbox);
    }

    /**
     * Run 16, AC-5. Rule (contract, account.html: "for GRACE or PAST_DUE an Update payment link").
     * Sends: GET /account with gf_token=T; the current subscription is PAST_DUE.
     * Expects: 200; a link href="/account/payment".
     */
    @Test
    void account_pastDue_showsUpdatePaymentLink() throws Exception {
        givenAccount(AccountPaymentPagesTest.pastDue());

        String html = page("/account");

        assertTrue(html.contains("href=\"/account/payment\""), "Update payment link missing: " + html);
        assertTrue(html.contains("Update payment"), "\"Update payment\" text missing");
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs what GET /account reads: /me, this current subscription, no sessions, no invoices. */
    private void givenAccount(CurrentSubscription subscription) {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription));
        when(subscriptionClient.listSessions("T")).thenReturn(List.of());
        when(subscriptionClient.listInvoices("T")).thenReturn(List.of());
    }

    /**
     * Finds the switch: the label with the exact text, its "for" id, and the checkbox with that id.
     *
     * @param html the account page
     * @return the checkbox's {@code <input ...>} tag
     */
    private static String switchCheckbox(String html) {
        Matcher label = Pattern.compile("<label\\b[^>]*\\bfor=\"([^\"]+)\"[^>]*>\\s*" + Pattern.quote(SWITCH_LABEL))
                .matcher(html);
        assertTrue(label.find(), "a <label for=...> with \"" + SWITCH_LABEL + "\" is missing: " + html);
        String id = label.group(1);
        String checkbox = null;
        Matcher input = INPUT_TAG.matcher(html);
        while (input.find()) {
            if (input.group().contains("id=\"" + id + "\"")) {
                checkbox = input.group();
            }
        }
        assertNotNull(checkbox, "no <input> with id=\"" + id + "\" for the label");
        assertTrue(checkbox.contains("type=\"checkbox\""), "the switch must be a checkbox: " + checkbox);
        return checkbox;
    }

    /** @return every {@code <form>...</form>} block of the page */
    private static List<String> forms(String html) {
        List<String> found = new ArrayList<>();
        Matcher form = FORM_BLOCK.matcher(html);
        while (form.find()) {
            found.add(form.group());
        }
        return found;
    }

    /** @return whether one of the forms has a hidden input name="outcome" value="{outcome}" */
    private static boolean hasHiddenOutcome(List<String> forms, String outcome) {
        for (String form : forms) {
            Matcher input = INPUT_TAG.matcher(form);
            while (input.find()) {
                String tag = input.group();
                if (tag.contains("type=\"hidden\"") && tag.contains("name=\"outcome\"")
                        && tag.contains("value=\"" + outcome + "\"")) {
                    return true;
                }
            }
        }
        return false;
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

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the payment page");
    }
}
