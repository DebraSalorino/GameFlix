package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.PendingChange;
import com.gameflix.web.dto.UpgradeQuote;
import com.gameflix.web.dto.UpgradeResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The plan-change pages of run 17-plan-changes (spec.md contract, SubscriptionPageController;
 * docs/SPEC-R2.md sections 7.5 and 8.2): the upgrade page with its simulated Pay and Decline, the
 * "Switch at renewal" and "Keep my current plan" buttons, and the plans page's {@code current}.
 *
 * <p>Where it sits: the browser asks {@link SubscriptionPageController}, which calls the
 * Subscription Service through {@link SubscriptionClient}. Here the controller methods are called
 * directly with a mocked client and a real {@link TokenCookie}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class PlanChangePagesTest {

    private static final String DECLINED_MESSAGE = "Your upgrade was not completed. Your plan has not changed.";

    // @Mock: a stand-in for the service client that does only what a test tells it to.
    @Mock
    private SubscriptionClient subscriptionClient;

    // The Catalog client the controller asks for the play page's cover (run 36); unused here.
    @Mock
    private CatalogClient catalogClient;

    /**
     * Run 17, AC-5. Rule (contract): signed in with a current subscription, the plans page gets
     * it as {@code current}.
     * Sends: GET /plans with gf_token=T; the current subscription is ACTIVE Premium.
     * Expects: view "plans"; model "current" = that subscription.
     */
    @Test
    void plans_signedInWithSubscription_addsCurrent() {
        CurrentSubscription premium = premiumSubscription(null);
        when(subscriptionClient.listPlans("T")).thenReturn(List.of());
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(premium));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().plans(signedInRequest(), model);

        assertEquals("plans", view);
        assertEquals(premium, model.getAttribute("current"));
    }

    /**
     * Run 17, AC-1. Rule (SPEC-R2 7.5): the upgrade page shows the quote.
     * Sends: GET /plans/3/upgrade with gf_token=T; the quote is Ultimate 2.42 EUR.
     * Expects: view "upgrade"; model "quote" = that quote.
     */
    @Test
    void upgradePage_showsQuote() {
        UpgradeQuote quote = new UpgradeQuote(3L, "Ultimate", new BigDecimal("2.42"), "EUR");
        when(subscriptionClient.upgradeQuote("T", 3L)).thenReturn(quote);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().upgradePage(3L, signedInRequest(), model);

        assertEquals("upgrade", view);
        assertEquals(quote, model.getAttribute("quote"));
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (contract): a 409 (not ACTIVE) or 400 (not higher) for the
     * quote goes back to the plans page with the changeError notice.
     * Sends: GET /plans/3/upgrade (service 409) and GET /plans/1/upgrade (service 400).
     * Expects: "redirect:/plans?changeError" for both.
     */
    @Test
    void upgradePage_refused_redirectsWithChangeError() {
        when(subscriptionClient.upgradeQuote("T", 3L))
                .thenThrow(ProfilePagesTest.conflict("Only an active subscription can change plan"));
        when(subscriptionClient.upgradeQuote("T", 1L))
                .thenThrow(ProfilePagesTest.clientError(HttpStatus.BAD_REQUEST, "Choose a higher plan to upgrade"));

        assertEquals("redirect:/plans?changeError",
                controller().upgradePage(3L, signedInRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/plans?changeError",
                controller().upgradePage(1L, signedInRequest(), new ExtendedModelMap()));
    }

    /**
     * Run 17, AC-2. Rule (SPEC-R2 7.5): Pay upgrades now and goes to the account page.
     * Sends: POST /plans/3/upgrade outcome=PAID with gf_token=T; the service answers the
     * subscription (status ACTIVE).
     * Expects: subscriptionClient.upgrade("T", 3, "PAID"); "redirect:/account?upgraded".
     */
    @Test
    void upgrade_paid_redirectsToAccount() {
        when(subscriptionClient.upgrade("T", 3L, "PAID")).thenReturn(new UpgradeResult("ACTIVE", null));

        String view = controller().upgrade(3L, "PAID", signedInRequest());

        assertEquals("redirect:/account?upgraded", view);
        verify(subscriptionClient).upgrade("T", 3L, "PAID");
    }

    /**
     * Run 17, AC-2. Rule (SPEC-R2 7.5): Decline leaves the plan as it is and says so on the plans page.
     * Sends: POST /plans/3/upgrade outcome=DECLINED with gf_token=T; the service answers
     * {"status":"DECLINED","message":"Your upgrade was not completed. Your plan has not changed."}.
     * Expects: "redirect:/plans?upgradeDeclined".
     */
    @Test
    void upgrade_declined_redirectsWithUpgradeDeclined() {
        when(subscriptionClient.upgrade("T", 3L, "DECLINED")).thenReturn(new UpgradeResult("DECLINED", DECLINED_MESSAGE));

        String view = controller().upgrade(3L, "DECLINED", signedInRequest());

        assertEquals("redirect:/plans?upgradeDeclined", view);
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (contract): a 400 or 409 for the upgrade goes back to the
     * plans page with the changeError notice.
     * Sends: POST /plans/1/upgrade outcome=PAID (service 400), POST /plans/3/upgrade outcome=PAID
     * (service 409).
     * Expects: "redirect:/plans?changeError" for both.
     */
    @Test
    void upgrade_refused_redirectsWithChangeError() {
        when(subscriptionClient.upgrade("T", 1L, "PAID"))
                .thenThrow(ProfilePagesTest.clientError(HttpStatus.BAD_REQUEST, "Choose a higher plan to upgrade"));
        when(subscriptionClient.upgrade("T", 3L, "PAID"))
                .thenThrow(ProfilePagesTest.conflict("Only an active subscription can change plan"));

        assertEquals("redirect:/plans?changeError", controller().upgrade(1L, "PAID", signedInRequest()));
        assertEquals("redirect:/plans?changeError", controller().upgrade(3L, "PAID", signedInRequest()));
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): "Switch at renewal" schedules the downgrade.
     * Sends: POST /plans/1/switch-at-renewal with gf_token=T.
     * Expects: subscriptionClient.schedulePendingChange("T", 1); "redirect:/plans?switchScheduled".
     */
    @Test
    void switchAtRenewal_schedulesAndRedirects() {
        when(subscriptionClient.schedulePendingChange("T", 1L))
                .thenReturn(new PendingChange("Essential", Instant.parse("2026-12-31T00:00:00Z")));

        String view = controller().switchAtRenewal(1L, signedInRequest());

        assertEquals("redirect:/plans?switchScheduled", view);
        verify(subscriptionClient).schedulePendingChange("T", 1L);
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (contract): a 400 or 409 for the downgrade goes back to the
     * plans page with the changeError notice.
     * Sends: POST /plans/3/switch-at-renewal (service 400) and POST /plans/1/switch-at-renewal
     * (service 409).
     * Expects: "redirect:/plans?changeError" for both.
     */
    @Test
    void switchAtRenewal_refused_redirectsWithChangeError() {
        when(subscriptionClient.schedulePendingChange("T", 3L)).thenThrow(
                ProfilePagesTest.clientError(HttpStatus.BAD_REQUEST, "Choose a lower plan to schedule a downgrade"));
        when(subscriptionClient.schedulePendingChange("T", 1L))
                .thenThrow(ProfilePagesTest.conflict("Only an active subscription can change plan"));

        assertEquals("redirect:/plans?changeError", controller().switchAtRenewal(3L, signedInRequest()));
        assertEquals("redirect:/plans?changeError", controller().switchAtRenewal(1L, signedInRequest()));
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): "Keep my current plan" removes the pending change.
     * Sends: POST /plans/pending-change/cancel with gf_token=T.
     * Expects: subscriptionClient.cancelPendingChange("T"); "redirect:/plans?switchCanceled".
     */
    @Test
    void keepCurrentPlan_cancelsAndRedirects() {
        String view = controller().keepCurrentPlan(signedInRequest());

        assertEquals("redirect:/plans?switchCanceled", view);
        verify(subscriptionClient).cancelPendingChange("T");
    }

    /**
     * Run 17. Rule (contract): the plan-change pages need a sign-in.
     * Sends: each of the four new handlers with no cookies.
     * Expects: "redirect:/login" for each; SubscriptionClient never called.
     */
    @Test
    void planChangePages_withoutToken_redirectToLogin() {
        SubscriptionPageController controller = controller();

        assertEquals("redirect:/login", controller.upgradePage(3L, new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.upgrade(3L, "PAID", new MockHttpServletRequest()));
        assertEquals("redirect:/login", controller.switchAtRenewal(1L, new MockHttpServletRequest()));
        assertEquals("redirect:/login", controller.keepCurrentPlan(new MockHttpServletRequest()));
        verifyNoInteractions(subscriptionClient);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with this test's mocks and a real TokenCookie */
    private SubscriptionPageController controller() {
        return new SubscriptionPageController(subscriptionClient, new TokenCookie(), catalogClient);
    }

    /** @return a browser request carrying gf_token=T and gf_refresh=R */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"), new Cookie("gf_refresh", "R"));
        return request;
    }

    /**
     * @param pendingChange the scheduled downgrade, or null
     * @return an ACTIVE Premium MONTHLY EUR subscription ending 2026-12-31T00:00Z
     */
    static CurrentSubscription premiumSubscription(PendingChange pendingChange) {
        return new CurrentSubscription(7L, "Premium", 2, "ACTIVE", "MONTHLY", "EUR",
                Instant.parse("2026-12-31T00:00:00Z"), 2, true, null, null, "OK", pendingChange);
    }
}
