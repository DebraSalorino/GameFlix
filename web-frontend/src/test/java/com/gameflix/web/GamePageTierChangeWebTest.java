package com.gameflix.web;

import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.UpcomingTierChange;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The game page's "Moves to {plan} on {date}" line (run 11-tier-schedule, spec.md AC-5;
 * idea.md "Behavior" 7; docs/SPEC-R2.md sections 6.1 and 8.2).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the catalog page controller, the error
 * advice, the profile check, both interceptors and their registration, and Thymeleaf, with
 * Mockito stand-ins for the three service clients. It sends a signed-out request through MockMvc
 * and reads the HTML. No server, network or service.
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
class GamePageTierChangeWebTest {

    // The three seeded plans, cheapest first.
    private static final List<PlanInfo> PLANS = List.of(
            new PlanInfo(1L, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.99"), "USD", 1),
            new PlanInfo(2L, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.99"), "USD", 2),
            new PlanInfo(3L, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.99"), "USD", 3));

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
    GamePageTierChangeWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-5: a scheduled tier change is shown with the new tier's plan name and the date (UTC).
     * Sends: GET /games/9 signed out; game 9 is tier 3 with upcomingTierChange
     * (2, 2026-12-17T00:00:00Z); the plans include tier 2 "Premium".
     * Expects: 200; the page contains "Moves to Premium on Dec 17, 2026".
     */
    @Test
    void upcomingChange_isShownWithPlanAndDate() throws Exception {
        when(catalogClient.getGame(9L)).thenReturn(game(9L,
                new UpcomingTierChange(2, Instant.parse("2026-12-17T00:00:00Z"))));
        when(subscriptionClient.listPlans(null)).thenReturn(PLANS);

        String html = page(9L);

        assertTrue(html.contains("Moves to Premium on Dec 17, 2026"), "tier change line missing: " + html);
    }

    /**
     * Rule AC-5: with no scheduled change, the page says nothing about moving.
     * Sends: GET /games/10 signed out; game 10 is tier 3 with upcomingTierChange null.
     * Expects: 200; the page does not contain "Moves to".
     */
    @Test
    void noUpcomingChange_showsNoMoveLine() throws Exception {
        when(catalogClient.getGame(10L)).thenReturn(game(10L, null));
        when(subscriptionClient.listPlans(null)).thenReturn(PLANS);

        String html = page(10L);

        assertFalse(html.contains("Moves to"), "no tier change was scheduled: " + html);
    }

    /** @return the rendered HTML of GET /games/{gameId}, after checking the status is 200 */
    private String page(Long gameId) throws Exception {
        return mockMvc.perform(get("/games/" + gameId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** @return a visible tier-3 game with the given upcoming tier change (or null) */
    private static GameDetail game(Long gameId, UpcomingTierChange upcoming) {
        return new GameDetail(gameId, "Hollow Crown of Vael", "Short.", "https://placehold.co/400x225",
                List.of("RPG"), 3, false, "Long.", "Publisher", "Developer", LocalDate.of(2026, 2, 1),
                List.of("EU", "UK", "US"), upcoming, null);
    }
}
