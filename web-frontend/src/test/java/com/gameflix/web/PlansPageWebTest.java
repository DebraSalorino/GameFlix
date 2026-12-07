package com.gameflix.web;

import com.gameflix.web.dto.PendingChange;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.UpgradeQuote;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rendered plans and upgrade pages of run 17-plan-changes (spec.md AC-5; idea.md "Done when"
 * 5; docs/SPEC-R2.md sections 7.5 and 8.2): for a Premium subscriber the plans page labels
 * Essential "Switch at renewal", Premium "Current plan" and Ultimate "Upgrade to Ultimate"; a
 * pending change shows "Keep my current plan"; the upgrade page shows the prorated amount with
 * simulated Pay and Decline.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link AccountCancelWebTest} but for
 * {@link SubscriptionPageController}. It starts the controller, the error advice, the profile
 * check, both interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the
 * three service clients. No server, network or service.
 */
// @WebMvcTest(SubscriptionPageController.class): start only the web layer, with this one controller.
@WebMvcTest(SubscriptionPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class PlansPageWebTest {

    private static final Long ESSENTIAL_ID = 1L;
    private static final Long PREMIUM_ID = 2L;
    private static final Long ULTIMATE_ID = 3L;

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
    PlansPageWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 17, AC-5 (idea.md "Done when" 5). Rule (SPEC-R2 8.2): for a Premium subscriber the three
     * plans are labelled by tier: the own plan "Current plan", a higher one "Upgrade to {name}"
     * (a link to its upgrade page), a lower one a POST "Switch at renewal"; no checkout form.
     * Sends: GET /plans with gf_token=T; plans Essential (1), Premium (2), Ultimate (3) in EUR; the
     * current subscription is ACTIVE Premium with no pending change.
     * Expects: 200; Premium's card says "Current plan"; Ultimate's card has a link
     * href="/plans/3/upgrade" with "Upgrade to Ultimate"; Essential's card has a POST form to
     * /plans/1/switch-at-renewal with "Switch at renewal"; no action="/checkout" anywhere.
     */
    @Test
    void plans_premiumSubscriber_labelsTheThreePlans() throws Exception {
        givenPlans("T");
        when(subscriptionClient.currentSubscription("T"))
                .thenReturn(Optional.of(PlanChangePagesTest.premiumSubscription(null)));

        String html = page("/plans", true);

        String premiumCard = card(html, PREMIUM_ID);
        String ultimateCard = card(html, ULTIMATE_ID);
        String essentialCard = card(html, ESSENTIAL_ID);
        assertTrue(premiumCard.contains("Current plan"), "Premium is not marked as the current plan: " + premiumCard);
        assertFalse(essentialCard.contains("Current plan"), "Essential must not say Current plan");
        assertFalse(ultimateCard.contains("Current plan"), "Ultimate must not say Current plan");
        assertTrue(ultimateCard.contains("href=\"/plans/" + ULTIMATE_ID + "/upgrade\""),
                "upgrade link missing on Ultimate: " + ultimateCard);
        assertTrue(ultimateCard.contains("Upgrade to Ultimate"), "\"Upgrade to Ultimate\" missing");
        assertPostForm(essentialCard, "/plans/" + ESSENTIAL_ID + "/switch-at-renewal");
        assertTrue(essentialCard.contains("Switch at renewal"), "\"Switch at renewal\" missing on Essential");
        assertFalse(premiumCard.contains("Switch at renewal"), "the current plan cannot be switched to");
        assertFalse(premiumCard.contains("Upgrade to"), "the current plan cannot be upgraded to");
        assertFalse(html.contains("action=\"/checkout\""), "a subscriber must not see checkout forms: " + html);
    }

    /**
     * Run 17, AC-5. Rule (SPEC-R2 8.2): a scheduled downgrade is shown with its date, and can be
     * undone with "Keep my current plan".
     * Sends: GET /plans with gf_token=T; ACTIVE Premium with pendingChange Essential on
     * 2026-12-31T00:00Z.
     * Expects: 200; "Switching to Essential on Dec 31, 2026"; a POST form to
     * /plans/pending-change/cancel with "Keep my current plan".
     */
    @Test
    void plans_withPendingChange_showsItAndKeepButton() throws Exception {
        givenPlans("T");
        PendingChange pending = new PendingChange("Essential", Instant.parse("2026-12-31T00:00:00Z"));
        when(subscriptionClient.currentSubscription("T"))
                .thenReturn(Optional.of(PlanChangePagesTest.premiumSubscription(pending)));

        String html = page("/plans", true);

        assertTrue(html.contains("Switching to Essential on Dec 31, 2026"), "pending change missing: " + html);
        assertPostForm(html, "/plans/pending-change/cancel");
        assertTrue(html.contains("Keep my current plan"), "\"Keep my current plan\" missing");
    }

    /**
     * Run 17. Rule (contract: "Without a current subscription: unchanged"): signed out, the plans
     * page still offers the checkout buttons.
     * Sends: GET /plans without cookies; the three plans in USD.
     * Expects: 200; "Choose Premium"; a form with action="/checkout"; no "Current plan".
     */
    @Test
    void plans_signedOut_keepsCheckoutButtons() throws Exception {
        givenPlans(null);

        String html = page("/plans", false);

        assertTrue(html.contains("Choose Premium"), "\"Choose Premium\" missing: " + html);
        assertTrue(html.contains("action=\"/checkout\""), "checkout form missing");
        assertFalse(html.contains("Current plan"), "signed out there is no current plan");
    }

    /**
     * Run 17, AC-1 and AC-2. Rule (SPEC-R2 7.5; contract upgrade.html): the upgrade page names the
     * plan and the prorated amount, with simulated Pay and Decline as POST forms (hidden outcome),
     * landmarks and no JavaScript.
     * Sends: GET /plans/3/upgrade with gf_token=T; the quote is Ultimate 2.42 EUR.
     * Expects: 200; "Upgrade to Ultimate"; "You pay 2.42 EUR now for the rest of this period.";
     * "Simulation only"; two POST forms to /plans/3/upgrade, one with hidden outcome PAID and one
     * with DECLINED; header, main, footer; no "<script".
     */
    @Test
    void upgradePage_rendersAmountAndPayDecline() throws Exception {
        when(subscriptionClient.upgradeQuote("T", ULTIMATE_ID))
                .thenReturn(new UpgradeQuote(ULTIMATE_ID, "Ultimate", new BigDecimal("2.42"), "EUR"));

        String html = page("/plans/" + ULTIMATE_ID + "/upgrade", true);

        assertTrue(html.contains("Upgrade to Ultimate"), "heading missing: " + html);
        assertTrue(html.contains("You pay 2.42 EUR now for the rest of this period."), "amount missing: " + html);
        assertTrue(html.contains("Simulation only"), "\"Simulation only\" missing");
        List<String> forms = formTags(html, "/plans/" + ULTIMATE_ID + "/upgrade");
        assertEquals(2, forms.size(), "expected two forms (Pay, Decline): " + html);
        for (String form : forms) {
            assertTrue(form.toLowerCase().contains("method=\"post\""), "upgrade forms must be POST: " + form);
        }
        assertTrue(hasHiddenOutcome(html, "PAID"), "hidden outcome PAID missing");
        assertTrue(hasHiddenOutcome(html, "DECLINED"), "hidden outcome DECLINED missing");
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the upgrade page");
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Stubs the three seeded plans (EUR when signed in, USD when not).
     *
     * @param token the token the page passes, or null when signed out
     */
    private void givenPlans(String token) {
        String currency = "USD";
        if (token != null) {
            currency = "EUR";
        }
        List<PlanInfo> plans = List.of(
                new PlanInfo(ESSENTIAL_ID, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.99"), currency, 1),
                new PlanInfo(PREMIUM_ID, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.99"), currency, 2),
                new PlanInfo(ULTIMATE_ID, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.99"), currency, 4));
        when(subscriptionClient.listPlans(token)).thenReturn(plans);
    }

    /**
     * @param path     the page to GET
     * @param signedIn true to send gf_token=T
     * @return the HTML, with Thymeleaf's escaped apostrophes turned back into '
     */
    private String page(String path, boolean signedIn) throws Exception {
        MockHttpServletRequestBuilder request = get(path).accept(MediaType.TEXT_HTML);
        if (signedIn) {
            request = request.cookie(new Cookie("gf_token", "T"));
        }
        String html = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return html.replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
    }

    /**
     * The HTML of one plan's card: from its heading id {@code plan-<id>} to the end of its section.
     *
     * @param html   the page
     * @param planId the plan
     * @return that card's HTML
     */
    private static String card(String html, Long planId) {
        int start = html.indexOf("id=\"plan-" + planId + "\"");
        assertTrue(start >= 0, "card of plan " + planId + " missing: " + html);
        int end = html.indexOf("</section>", start);
        assertTrue(end >= 0, "card of plan " + planId + " is not closed");
        return html.substring(start, end);
    }

    /**
     * @param html   some HTML
     * @param action the form action to look for
     * @return every opening {@code <form ...>} tag with that action
     */
    private static List<String> formTags(String html, String action) {
        List<String> found = new ArrayList<>();
        Matcher matcher = Pattern.compile("<form[^>]*>").matcher(html);
        while (matcher.find()) {
            String tag = matcher.group();
            if (tag.contains("action=\"" + action + "\"")) {
                found.add(tag);
            }
        }
        return found;
    }

    /** Checks that the HTML has a POST form with this action. */
    private static void assertPostForm(String html, String action) {
        List<String> forms = formTags(html, action);
        assertFalse(forms.isEmpty(), "form to " + action + " missing: " + html);
        assertTrue(forms.get(0).toLowerCase().contains("method=\"post\""), "the form to " + action + " must be a POST");
    }

    /**
     * @param html  the page
     * @param value PAID or DECLINED
     * @return true when an {@code <input type="hidden" name="outcome" value="...">} exists
     */
    private static boolean hasHiddenOutcome(String html, String value) {
        Matcher matcher = Pattern.compile("<input[^>]*>").matcher(html);
        while (matcher.find()) {
            String tag = matcher.group();
            if (tag.contains("type=\"hidden\"") && tag.contains("name=\"outcome\"")
                    && tag.contains("value=\"" + value + "\"")) {
                return true;
            }
        }
        return false;
    }
}
