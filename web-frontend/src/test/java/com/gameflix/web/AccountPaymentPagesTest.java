package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The payment pages of run 16-renewal-and-grace (spec.md contract, AccountPageController; AC-5;
 * docs/SPEC-R2.md sections 7.4 and 8.2): {@code GET /account/payment}, {@code POST /account/payment}
 * (simulated Pay or Decline) and {@code POST /account/payment-method} (the simulation switch).
 *
 * <p>Where it sits: the browser asks {@link AccountPageController}, which calls the Subscription
 * Service through {@link SubscriptionClient}. Here the controller methods are called directly with
 * mocked clients and a real {@link TokenCookie}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AccountPaymentPagesTest {

    // @Mock: stand-ins for the service clients that do only what a test tells them to.
    @Mock
    private AuthClient authClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    /**
     * Run 16, AC-5. Rule (contract): the payment page is shown for a GRACE subscription.
     * Sends: GET /account/payment with gf_token=T; the current subscription is GRACE.
     * Expects: view "payment" with model attribute "subscription" = that subscription.
     */
    @Test
    void paymentPage_grace_showsPaymentPage() {
        CurrentSubscription grace = grace();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(grace));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().paymentPage(signedInRequest(), model);

        assertEquals("payment", view);
        assertEquals(grace, model.getAttribute("subscription"));
    }

    /**
     * Run 16, AC-5. Rule (contract): PAST_DUE also has a payment to make.
     * Sends: GET /account/payment with gf_token=T; the current subscription is PAST_DUE.
     * Expects: view "payment" with that subscription in the model.
     */
    @Test
    void paymentPage_pastDue_showsPaymentPage() {
        CurrentSubscription pastDue = pastDue();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(pastDue));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().paymentPage(signedInRequest(), model);

        assertEquals("payment", view);
        assertEquals(pastDue, model.getAttribute("subscription"));
    }

    /**
     * Run 16. EDGE CASE. Rule (contract): an ACTIVE subscription has nothing to pay, so the page
     * sends the user back to the account page.
     * Sends: GET /account/payment with gf_token=T; the current subscription is ACTIVE.
     * Expects: "redirect:/account".
     */
    @Test
    void paymentPage_active_redirectsToAccount() {
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountCancelPagesTest.active()));

        String view = controller().paymentPage(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account", view);
    }

    /**
     * Run 16. EDGE CASE. Rule (contract): with no current subscription there is nothing to pay.
     * Sends: GET /account/payment with gf_token=T; no current subscription.
     * Expects: "redirect:/account".
     */
    @Test
    void paymentPage_noSubscription_redirectsToAccount() {
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.empty());

        String view = controller().paymentPage(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account", view);
    }

    /**
     * Run 16. Rule (contract): the three payment actions need a sign-in.
     * Sends: GET /account/payment, POST /account/payment (PAID) and POST /account/payment-method
     * (failing) with no cookies.
     * Expects: "redirect:/login" for all three; SubscriptionClient never called.
     */
    @Test
    void paymentPages_withoutToken_redirectToLogin() {
        AccountPageController controller = controller();

        assertEquals("redirect:/login", controller.paymentPage(new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.recoverPayment("PAID", new MockHttpServletRequest()));
        assertEquals("redirect:/login", controller.setPaymentMethod(true, new MockHttpServletRequest()));
        verifyNoInteractions(subscriptionClient);
    }

    /**
     * Run 16, AC-5. Rule (SPEC-R2 7.4): the simulated Pay button recovers the payment.
     * Sends: POST /account/payment outcome=PAID with gf_token=T.
     * Expects: subscriptionClient.recoverPayment("T", "PAID"); "redirect:/account?recovered".
     */
    @Test
    void recoverPayment_paid_redirectsWithRecovered() {
        when(subscriptionClient.recoverPayment("T", "PAID")).thenReturn(AccountCancelPagesTest.active());

        String view = controller().recoverPayment("PAID", signedInRequest());

        assertEquals("redirect:/account?recovered", view);
        verify(subscriptionClient).recoverPayment("T", "PAID");
    }

    /**
     * Run 16, AC-5. Rule (SPEC-R2 7.4): the simulated Decline button records a failed payment.
     * Sends: POST /account/payment outcome=DECLINED with gf_token=T.
     * Expects: subscriptionClient.recoverPayment("T", "DECLINED"); "redirect:/account?paymentDeclined".
     */
    @Test
    void recoverPayment_declined_redirectsWithPaymentDeclined() {
        when(subscriptionClient.recoverPayment("T", "DECLINED")).thenReturn(grace());

        String view = controller().recoverPayment("DECLINED", signedInRequest());

        assertEquals("redirect:/account?paymentDeclined", view);
        verify(subscriptionClient).recoverPayment("T", "DECLINED");
    }

    /**
     * Run 16. EDGE CASE. Rule (contract): a 409 (nothing to recover, for example after paying in
     * another tab) goes back to the account page.
     * Sends: POST /account/payment outcome=PAID with gf_token=T while the service answers 409
     * {"message":"This subscription has no payment to recover"}.
     * Expects: "redirect:/account".
     */
    @Test
    void recoverPayment_conflict_redirectsToAccount() {
        when(subscriptionClient.recoverPayment("T", "PAID"))
                .thenThrow(ProfilePagesTest.conflict("This subscription has no payment to recover"));

        String view = controller().recoverPayment("PAID", signedInRequest());

        assertEquals("redirect:/account", view);
    }

    /**
     * Run 16, AC-5. Rule (contract): the ticked simulation switch sets the method to FAILING.
     * Sends: POST /account/payment-method failing=true with gf_token=T.
     * Expects: subscriptionClient.setSimulatedPaymentMethod("T", "FAILING");
     * "redirect:/account?paymentMethodSaved".
     */
    @Test
    void setPaymentMethod_failing_savesFailing() {
        when(subscriptionClient.setSimulatedPaymentMethod("T", "FAILING")).thenReturn(AccountCancelPagesTest.active());

        String view = controller().setPaymentMethod(true, signedInRequest());

        assertEquals("redirect:/account?paymentMethodSaved", view);
        verify(subscriptionClient).setSimulatedPaymentMethod("T", "FAILING");
    }

    /**
     * Run 16, AC-5. Rule (contract: `failing` missing → "OK"): the unticked switch sets the method
     * back to OK.
     * Sends: POST /account/payment-method without failing (false) with gf_token=T.
     * Expects: subscriptionClient.setSimulatedPaymentMethod("T", "OK");
     * "redirect:/account?paymentMethodSaved".
     */
    @Test
    void setPaymentMethod_notFailing_savesOk() {
        when(subscriptionClient.setSimulatedPaymentMethod("T", "OK")).thenReturn(AccountCancelPagesTest.active());

        String view = controller().setPaymentMethod(false, signedInRequest());

        assertEquals("redirect:/account?paymentMethodSaved", view);
        verify(subscriptionClient).setSimulatedPaymentMethod("T", "OK");
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with this test's mocks and a real TokenCookie */
    private AccountPageController controller() {
        return new AccountPageController(authClient, subscriptionClient, new TokenCookie());
    }

    /** @return a browser request carrying gf_token=T and gf_refresh=R */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"), new Cookie("gf_refresh", "R"));
        return request;
    }

    /**
     * @return a GRACE Premium subscription whose period ended Dec 7 and whose grace ends
     *         2026-12-14T09:00:00Z, method FAILING
     */
    static CurrentSubscription grace() {
        return new CurrentSubscription(7L, "Premium", 2, "GRACE", "MONTHLY", "EUR",
                Instant.parse("2026-12-07T09:00:00Z"), 2, true, null,
                Instant.parse("2026-12-14T09:00:00Z"), "FAILING", null);
    }

    /** @return a PAST_DUE Premium subscription (grace over, no access), method FAILING */
    static CurrentSubscription pastDue() {
        return new CurrentSubscription(7L, "Premium", 2, "PAST_DUE", "MONTHLY", "EUR",
                Instant.parse("2026-11-29T09:00:00Z"), 2, false, null,
                Instant.parse("2026-12-06T09:00:00Z"), "FAILING", null);
    }
}
