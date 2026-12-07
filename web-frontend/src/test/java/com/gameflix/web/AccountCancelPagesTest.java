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
 * The cancellation pages of run 15-subscription-states (spec.md contract, AccountPageController;
 * AC-5; docs/SPEC-R2.md sections 7.3 and 8.2): {@code GET /account/cancel} (the confirmation
 * step) and {@code POST /account/cancel}.
 *
 * <p>Where it sits: the browser asks {@link AccountPageController}, which calls the Subscription
 * Service through {@link SubscriptionClient}. Here the controller methods are called directly with
 * mocked clients and a real {@link TokenCookie}. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AccountCancelPagesTest {

    // @Mock: stand-ins for the service clients that do only what a test tells them to.
    @Mock
    private AuthClient authClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    /**
     * Run 15, AC-5. Rule: the confirmation step shows the plan that would be canceled.
     * Sends: GET /account/cancel with gf_token=T; the current subscription is ACTIVE Premium
     * ending 2026-12-31.
     * Expects: view "cancel-confirm" with model attribute "subscription" = that subscription.
     */
    @Test
    void cancelConfirm_withCurrent_showsConfirmation() {
        CurrentSubscription active = active();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(active));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().cancelConfirm(signedInRequest(), model);

        assertEquals("cancel-confirm", view);
        assertEquals(active, model.getAttribute("subscription"));
    }

    /**
     * Run 15. EDGE CASE. Rule (contract): with no current subscription there is nothing to cancel.
     * Sends: GET /account/cancel with gf_token=T; the service has no current subscription.
     * Expects: "redirect:/account".
     */
    @Test
    void cancelConfirm_withoutCurrent_redirectsToAccount() {
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.empty());

        String view = controller().cancelConfirm(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account", view);
    }

    /**
     * Run 15. Rule (contract): the cancel pages need a sign-in.
     * Sends: GET and POST /account/cancel with no cookies.
     * Expects: "redirect:/login" for both; SubscriptionClient never called.
     */
    @Test
    void cancelPages_withoutToken_redirectToLogin() {
        AccountPageController controller = controller();

        assertEquals("redirect:/login", controller.cancelConfirm(new MockHttpServletRequest(), new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.cancel(new MockHttpServletRequest()));
        verifyNoInteractions(subscriptionClient);
    }

    /**
     * Run 15, AC-5. Rule (SPEC-R2 7.3): confirming cancels the plan at period end.
     * Sends: POST /account/cancel with gf_token=T.
     * Expects: subscriptionClient.cancel("T"); "redirect:/account?canceled".
     */
    @Test
    void cancel_post_callsServiceAndRedirects() {
        when(subscriptionClient.cancel("T")).thenReturn(canceled());

        String view = controller().cancel(signedInRequest());

        assertEquals("redirect:/account?canceled", view);
        verify(subscriptionClient).cancel("T");
    }

    /**
     * Run 15. EDGE CASE. Rule (contract): a 409 (not ACTIVE) goes back to the account page with
     * the cancelError notice.
     * Sends: POST /account/cancel with gf_token=T while the service answers 409
     * {"message":"Only an active subscription can be canceled"}.
     * Expects: "redirect:/account?cancelError".
     */
    @Test
    void cancel_conflict_redirectsWithCancelError() {
        when(subscriptionClient.cancel("T"))
                .thenThrow(ProfilePagesTest.conflict("Only an active subscription can be canceled"));

        String view = controller().cancel(signedInRequest());

        assertEquals("redirect:/account?cancelError", view);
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

    /** @return an ACTIVE Premium subscription ending 2026-12-31 at noon UTC */
    static CurrentSubscription active() {
        return new CurrentSubscription(7L, "Premium", 2, "ACTIVE", "MONTHLY", "EUR",
                Instant.parse("2026-12-31T12:00:00Z"), 2, true, null, null, "OK", null);
    }

    /** @return the same subscription after cancellation on Dec 8 */
    static CurrentSubscription canceled() {
        return new CurrentSubscription(7L, "Premium", 2, "CANCELED", "MONTHLY", "EUR",
                Instant.parse("2026-12-31T12:00:00Z"), 2, true, Instant.parse("2026-12-08T12:00:00Z"), null, "OK", null);
    }

    /**
     * Run 15 review. Rule: the confirmation page is offered only for an ACTIVE plan.
     * Sends: GET /account/cancel with gf_token=T when the current subscription is CANCELED.
     * Expects: "redirect:/account".
     */
    @Test
    void cancelConfirm_forCanceledPlan_redirectsToAccount() {
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(canceled()));

        String view = controller().cancelConfirm(signedInRequest(), new ExtendedModelMap());

        assertEquals("redirect:/account", view);
    }
}
