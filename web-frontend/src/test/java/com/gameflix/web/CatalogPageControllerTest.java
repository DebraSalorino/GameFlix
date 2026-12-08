package com.gameflix.web;

import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.PlanInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the game detail page's "changes with who is looking" rule
 * ({@link CatalogPageController#gameDetail}; docs/SPEC.md section 8, M-03).
 *
 * <p>The two service clients are Mockito mocks, the request is a Spring test request with or
 * without the {@code gf_token} cookie, and no server or network is involved.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class CatalogPageControllerTest {

    // @Mock: stand-ins that return only what each test tells them to.
    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    private CatalogPageController controller;

    // A tier-2 (Premium) game, and the three seeded plans.
    private final GameDetail premiumGame = new GameDetail(5L, "Ember Wastes Run", "Short.", "https://placehold.co/400x225",
            List.of("Action"), 2, true, "Long.", "Publisher", "Developer", LocalDate.of(2026, 3, 27), List.of("US", "EU", "UK"), null, null);
    private final List<PlanInfo> plans = List.of(
            new PlanInfo(1L, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.99"), "USD", 1),
            new PlanInfo(2L, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.99"), "USD", 2),
            new PlanInfo(3L, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.99"), "USD", 3));

    /** Builds the real controller with the mocks and a real TokenCookie. */
    @BeforeEach
    void setUp() {
        controller = new CatalogPageController(catalogClient, subscriptionClient, new TokenCookie());
        when(catalogClient.getGame(5L)).thenReturn(premiumGame);
    }

    /**
     * Rule: not signed in → the page offers Register and names the plan that includes the game.
     * Sends: GET /games/5 with no cookie.
     * Expects: viewerState "signedOut", requiredPlanName "Premium", template "game".
     */
    @Test
    void notSignedIn_showsRegister() {
        when(subscriptionClient.listPlans(null)).thenReturn(plans);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.gameDetail(5L, new MockHttpServletRequest(), model);

        assertEquals("game", view);
        assertEquals(CatalogPageController.VIEWER_SIGNED_OUT, model.get("viewerState"));
        assertEquals("Premium", model.get("requiredPlanName"));
    }

    /**
     * Rule: signed in without a plan → Subscribe.
     * Sends: GET /games/5 with a cookie; Subscription answers "no active subscription".
     * Expects: viewerState "noPlan".
     */
    @Test
    void signedInWithoutPlan_showsSubscribe() {
        when(subscriptionClient.listPlans("token-1")).thenReturn(plans);
        when(subscriptionClient.currentSubscription("token-1")).thenReturn(Optional.empty());
        ExtendedModelMap model = new ExtendedModelMap();

        controller.gameDetail(5L, requestWithToken("token-1"), model);

        assertEquals(CatalogPageController.VIEWER_NO_PLAN, model.get("viewerState"));
    }

    /**
     * Rule: plan covers the tier → "Included in your plan" and Play.
     * Sends: GET /games/5 (tier 2) with an Ultimate (tier 3) subscription.
     * Expects: viewerState "included".
     */
    @Test
    void planCoversTier_showsPlay() {
        when(subscriptionClient.listPlans("token-1")).thenReturn(plans);
        when(subscriptionClient.currentSubscription("token-1")).thenReturn(Optional.of(subscription("Ultimate", 3)));
        ExtendedModelMap model = new ExtendedModelMap();

        controller.gameDetail(5L, requestWithToken("token-1"), model);

        assertEquals(CatalogPageController.VIEWER_INCLUDED, model.get("viewerState"));
    }

    /**
     * EDGE CASE. Rule: plan too low → "Upgrade to {plan} to play".
     * Sends: GET /games/5 (tier 2) with an Essential (tier 1) subscription.
     * Expects: viewerState "upgrade" and requiredPlanName "Premium".
     */
    @Test
    void planTooLow_showsUpgradeToRequiredPlan() {
        when(subscriptionClient.listPlans("token-1")).thenReturn(plans);
        when(subscriptionClient.currentSubscription("token-1")).thenReturn(Optional.of(subscription("Essential", 1)));
        ExtendedModelMap model = new ExtendedModelMap();

        controller.gameDetail(5L, requestWithToken("token-1"), model);

        assertEquals(CatalogPageController.VIEWER_UPGRADE, model.get("viewerState"));
        assertEquals("Premium", model.get("requiredPlanName"));
    }

    /** @return a request carrying the gf_token cookie */
    private static MockHttpServletRequest requestWithToken(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(TokenCookie.COOKIE_NAME, token));
        return request;
    }

    /** @return an active monthly subscription to the named plan */
    private static CurrentSubscription subscription(String planName, int tierRank) {
        // Run 15 fixture change: the four new components (hasAccess, canceledAt, graceEndsAt,
        // paymentMethodStatus).
        return new CurrentSubscription(1L, planName, tierRank, "ACTIVE", "MONTHLY", "USD",
                Instant.parse("2027-01-01T00:00:00Z"), tierRank, true, null, null, "OK", null);
    }

    /**
     * Run 15 review. Rule: a subscription that gives no access now (hasAccess false, for example
     * PAST_DUE) never shows "Included in your plan", even when its tier is high enough.
     * Sends: GET /games/5 with an Ultimate subscription whose hasAccess is false.
     * Expects: viewerState "noAccess".
     */
    @Test
    void currentWithoutAccess_showsNoAccess() {
        when(subscriptionClient.listPlans("token-1")).thenReturn(plans);
        CurrentSubscription pastDue = new CurrentSubscription(1L, "Ultimate", 3, "PAST_DUE", "MONTHLY", "USD",
                Instant.parse("2026-11-01T00:00:00Z"), 3, false, null, null, "FAILING", null);
        when(subscriptionClient.currentSubscription("token-1")).thenReturn(Optional.of(pastDue));
        ExtendedModelMap model = new ExtendedModelMap();

        controller.gameDetail(5L, requestWithToken("token-1"), model);

        assertEquals(CatalogPageController.VIEWER_NO_ACCESS, model.get("viewerState"));
    }
}
