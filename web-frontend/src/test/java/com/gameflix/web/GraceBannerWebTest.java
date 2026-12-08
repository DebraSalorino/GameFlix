package com.gameflix.web;

import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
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
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The grace banner of run 16-renewal-and-grace (spec.md contract, ServiceErrorHandler
 * {@code graceEndsOn} and fragments.html; AC-4; idea.md "Done when" 4; docs/SPEC-R2.md section
 * 8.2): every signed-in page shows "Your last payment failed. Your access ends on {date}." with an
 * "Update payment" link, but only while the subscription is in GRACE.
 *
 * <p>Where it sits: a Spring MVC "slice" test on the catalog home page (any signed-in page would
 * do). It starts the catalog page controller, the error advice, the profile check, both
 * interceptors and their registration, and Thymeleaf, with Mockito stand-ins for the three
 * service clients. It sends GET / through MockMvc and reads the HTML. No server or network.
 */
// @WebMvcTest(CatalogPageController.class): start only the web layer, with this one controller.
@WebMvcTest(CatalogPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class GraceBannerWebTest {

    // The banner text for a grace period ending 2026-12-14T09:00:00Z (idea.md Behavior example).
    private static final String BANNER = "Your last payment failed. Your access ends on Dec 14, 2026.";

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
    GraceBannerWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Run 16, AC-4. Rule (SPEC-R2 8.2; idea.md Behavior): while GRACE, a signed-in page shows the
     * banner with the date grace ends (English, UTC) and an "Update payment" link.
     * Sends: GET / with gf_token=T; the current subscription is GRACE with graceEndsAt
     * 2026-12-14T09:00:00Z.
     * Expects: 200; "Your last payment failed. Your access ends on Dec 14, 2026."; "Update payment";
     * href="/account/payment"; the banner has role="status".
     */
    @Test
    void grace_signedIn_showsBanner() throws Exception {
        givenHomePage();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountPaymentPagesTest.grace()));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains(BANNER), "grace banner missing: " + html);
        assertTrue(html.contains("Update payment"), "\"Update payment\" link text missing");
        assertTrue(html.contains("href=\"/account/payment\""), "link to /account/payment missing");
        assertTrue(html.contains("role=\"status\""), "the banner needs role=\"status\"");
    }

    /**
     * Run 16, AC-4. Rule: an ACTIVE subscription shows no banner.
     * Sends: GET / with gf_token=T; the current subscription is ACTIVE.
     * Expects: 200; no "Your last payment failed".
     */
    @Test
    void active_signedIn_noBanner() throws Exception {
        givenHomePage();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountCancelPagesTest.active()));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("Your last payment failed"), "no banner for an ACTIVE plan: " + html);
    }

    /**
     * Run 16, AC-4. EDGE CASE. Rule: PAST_DUE is past the grace period, so the grace banner is not
     * shown (access has already ended).
     * Sends: GET / with gf_token=T; the current subscription is PAST_DUE.
     * Expects: 200; no "Your last payment failed".
     */
    @Test
    void pastDue_signedIn_noGraceBanner() throws Exception {
        givenHomePage();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountPaymentPagesTest.pastDue()));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertFalse(html.contains("Your last payment failed"), "the grace banner is for GRACE only: " + html);
    }

    /**
     * Run 16, AC-4. Rule: a signed-out visitor sees no banner and costs no subscription call.
     * Sends: GET / with no cookies.
     * Expects: 200; no "Your last payment failed"; currentSubscription never called.
     */
    @Test
    void signedOut_noBanner_noSubscriptionCall() throws Exception {
        givenHomePage();

        String html = page(get("/"));

        assertFalse(html.contains("Your last payment failed"), "no banner when signed out");
        verify(subscriptionClient, never()).currentSubscription(any());
    }

    /**
     * Run 16. EDGE CASE. Rule (contract: "any RestClientException → null"): the banner is an extra;
     * if the Subscription Service cannot be reached the page still renders, without it.
     * Sends: GET / with gf_token=T while currentSubscription throws ResourceAccessException.
     * Expects: 200; the game list ("Ember Wastes Run"); no "Your last payment failed".
     */
    @Test
    void subscriptionServiceDown_pageStillRenders() throws Exception {
        givenHomePage();
        when(subscriptionClient.currentSubscription("T")).thenThrow(new ResourceAccessException("Subscription down"));

        String html = page(get("/").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("Ember Wastes Run"), "the page itself must still render: " + html);
        assertFalse(html.contains("Your last payment failed"), "no banner without data");
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs what the home page reads from Catalog: one game, no genres. */
    private void givenHomePage() {
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(new GameSummary(5L, "Ember Wastes Run", "Short.",
                        "https://placehold.co/400x225", List.of("Action"), 1, false, null, null)), 0, 12, 1, 1));
    }

    /**
     * Sends the request as a browser would, expects 200 and returns the HTML.
     *
     * @param request the GET request, with or without the sign-in cookie
     * @return the HTML, with Thymeleaf's escaped apostrophes turned back into '
     */
    private String page(MockHttpServletRequestBuilder request) throws Exception {
        String html = mockMvc.perform(request.accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return html.replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
    }
}
