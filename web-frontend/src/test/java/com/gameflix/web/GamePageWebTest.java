package com.gameflix.web;

import com.gameflix.web.dto.AccessCheck;
import com.gameflix.web.dto.AccessCheckCondition;
import com.gameflix.web.dto.AccessRow;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.GamePage;
import com.gameflix.web.dto.GameSummary;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rebuilt game page (run 35-game-page, spec.md AC-2 to AC-6 web part and AC-9; idea.md
 * "Behavior" and "Done when" 2 to 4; docs/design/DESIGN.md "Page layouts: Game page" and
 * "Access checklist").
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the catalog page controller, the error
 * advice, the profile check, both interceptors and their registration, and Thymeleaf, with
 * Mockito stand-ins for the three service clients. It sends requests through MockMvc and reads
 * the HTML (and, for a few checks, the model). No server, network or service.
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
class GamePageWebTest {

    private static final Long ACCOUNT_ID = 12L;
    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");

    // Game 5 is the tier-2 (Premium) game; game 9 is the tier-3 (Ultimate) game.
    private static final Long PREMIUM_GAME_ID = 5L;
    private static final Long ULTIMATE_GAME_ID = 9L;

    // The three seeded plans, cheapest first.
    private static final List<PlanInfo> PLANS = List.of(
            new PlanInfo(1L, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.99"), "USD", 1),
            new PlanInfo(2L, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.99"), "USD", 2),
            new PlanInfo(3L, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.99"), "USD", 3));

    // The five conditions for a Premium subscriber on the Premium game: all passed.
    private static final List<AccessCheckCondition> ALL_PASSED = List.of(
            new AccessCheckCondition("SUBSCRIPTION", true, "Active until January 1, 2027"),
            new AccessCheckCondition("PLAN", true, "Premium covers this game"),
            new AccessCheckCondition("AVAILABILITY", true, "In the catalog until March 31, 2027"),
            new AccessCheckCondition("REGION", true, "Available in the United States"),
            new AccessCheckCondition("SESSIONS", true, "1 of 2 in use"));

    // The five conditions for an Essential subscriber on the Premium game: the plan is not met.
    private static final List<AccessCheckCondition> PLAN_NOT_MET = List.of(
            new AccessCheckCondition("SUBSCRIPTION", true, "Active until January 1, 2027"),
            new AccessCheckCondition("PLAN", false, "Essential does not include Premium games"),
            new AccessCheckCondition("AVAILABILITY", true, "In the catalog until March 31, 2027"),
            new AccessCheckCondition("REGION", true, "Available in the United States"),
            new AccessCheckCondition("SESSIONS", true, "0 of 1 in use"));

    // The labels the page shows for the five keys, in the service's order (spec.md "Controller").
    private static final List<String> LABELS = List.of("Subscription", "Plan", "Availability", "Region", "Sessions");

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
    GamePageWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Every test: games 5 (Premium) and 9 (Ultimate) exist, the plans are the seeded three (signed
     * in or out), and "More like this" finds nothing unless a test says otherwise.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void catalog() {
        when(catalogClient.getGame(PREMIUM_GAME_ID)).thenReturn(game(PREMIUM_GAME_ID, "Ember Wastes Run", 2, null));
        when(catalogClient.getGame(ULTIMATE_GAME_ID)).thenReturn(game(ULTIMATE_GAME_ID, "Hollow Crown of Vael", 3, null));
        when(subscriptionClient.listPlans(any())).thenReturn(PLANS);
        when(catalogClient.searchGames(any(), any(), any(), any(), any()))
                .thenReturn(new GamePage(List.of(), 0, 20, 0L, 0));
    }

    // ------------------------------------------------------------------ AC-2: viewer states

    /**
     * Rule AC-2: a visitor sees the register call to action, no access checklist, and the
     * access-check endpoint is never asked (it needs a token).
     * Sends: GET /games/5 with no cookies.
     * Expects: 200; "This game needs the Premium plan or higher." and "Register"; no "Your access";
     * accessCheck never called; model accessCheck null.
     */
    @Test
    void signedOut_showsRegister_andNoChecklist() throws Exception {
        MvcResult result = perform(get("/games/5"));
        String html = result.getResponse().getContentAsString();

        assertTrue(html.contains("This game needs the Premium plan or higher."), "visitor wording missing: " + html);
        assertTrue(html.contains("Register"), "Register link missing");
        assertFalse(html.contains("Your access"), "a visitor has no access checklist: " + html);
        assertNull(model(result).get("accessCheck"), "accessCheck is null for a visitor");
        verify(subscriptionClient, never()).accessCheck(any(), any());
    }

    /**
     * Rule AC-2: signed in without a plan keeps the existing wording.
     * Sends: GET /games/5 with gf_token=T; currentSubscription is empty; accessCheck says no
     * subscription.
     * Expects: 200; "You do not have a plan yet.".
     */
    @Test
    void noPlan_showsExistingWording() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.empty());
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID)).thenReturn(noSubscriptionCheck());

        String html = html(get("/games/5").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("You do not have a plan yet."), "no-plan wording missing: " + html);
    }

    /**
     * Rule AC-2: a plan that covers the game shows "Included in your plan", the Play form, the
     * five-row "Your access" checklist and the sessions line with the selected profile's name.
     * Sends: GET /games/5 (tier 2) with gf_token=T; profile Debra selected; a Premium (tier 2)
     * subscription; accessCheck answers allowed with five passed conditions, SESSIONS "1 of 2 in use".
     * Expects: 200; "Included in your plan"; a form action "/play/5"; "Your access"; five li in the
     * gf-access-list; "Playing as Debra. 1 of 2 sessions in use."; model sessionCounts "1 of 2" and
     * five accessRows labelled Subscription, Plan, Availability, Region, Sessions.
     */
    @Test
    void included_showsPlay_checklist_andSessionsLine() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Premium", 2, true)));
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID))
                .thenReturn(new AccessCheck(PREMIUM_GAME_ID, true, null, ALL_PASSED));

        MvcResult result = perform(get("/games/5").cookie(new Cookie("gf_token", "T")));
        String html = result.getResponse().getContentAsString();

        assertTrue(html.contains("Included in your plan"), "included wording missing: " + html);
        assertTrue(html.contains("action=\"/play/5\""), "Play form missing: " + html);
        assertTrue(html.contains("Your access"), "Your access heading missing: " + html);
        assertEquals(5, checklistItems(html).size(), "five checklist rows expected: " + html);
        assertTrue(html.contains("Playing as Debra. 1 of 2 sessions in use."), "sessions line missing: " + html);

        Map<String, Object> model = model(result);
        assertEquals("1 of 2", model.get("sessionCounts"));
        List<String> labels = new ArrayList<>();
        for (Object row : (List<?>) model.get("accessRows")) {
            labels.add(((AccessRow) row).label());
        }
        assertEquals(LABELS, labels);
    }

    /**
     * Rule AC-2: a plan below the game's tier keeps the upgrade wording and link.
     * Sends: GET /games/9 (tier 3) with gf_token=T; a Premium (tier 2) subscription; accessCheck
     * answers TIER_TOO_LOW.
     * Expects: 200; "Upgrade to Ultimate to play" and "See the plans".
     */
    @Test
    void upgrade_showsExistingWording() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Premium", 2, true)));
        List<AccessCheckCondition> conditions = List.of(
                new AccessCheckCondition("SUBSCRIPTION", true, "Active until January 1, 2027"),
                new AccessCheckCondition("PLAN", false, "Premium does not include Ultimate games"),
                new AccessCheckCondition("AVAILABILITY", true, "In the catalog until March 31, 2027"),
                new AccessCheckCondition("REGION", true, "Available in the United States"),
                new AccessCheckCondition("SESSIONS", true, "0 of 2 in use"));
        when(subscriptionClient.accessCheck("T", ULTIMATE_GAME_ID))
                .thenReturn(new AccessCheck(ULTIMATE_GAME_ID, false, "TIER_TOO_LOW", conditions));

        String html = html(get("/games/9").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("Upgrade to Ultimate to play"), "upgrade wording missing: " + html);
        assertTrue(html.contains("See the plans"), "upgrade link missing: " + html);
    }

    /**
     * Rule AC-2: a subscription without access (hasAccess false) keeps the existing wording.
     * Sends: GET /games/5 with gf_token=T; a Premium subscription with hasAccess false;
     * accessCheck says the subscription is not met.
     * Expects: 200; "Your plan does not give access right now.".
     */
    @Test
    void noAccess_showsExistingWording() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Premium", 2, false)));
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID)).thenReturn(noSubscriptionCheck());

        String html = html(get("/games/5").cookie(new Cookie("gf_token", "T")));

        assertTrue(html.contains("Your plan does not give access right now."), "no-access wording missing: " + html);
    }

    // ------------------------------------------------------------------ AC-3: access-check fails

    /**
     * Rule AC-3: when the access-check call fails, the page still renders with the action panel
     * and a one-line notice instead of the checklist.
     * Sends: GET /games/5 with gf_token=T; a Premium subscription; accessCheck throws a
     * ResourceAccessException.
     * Expects: 200; "Access details are unavailable right now."; no gf-access-list; the action
     * panel (aria-label "How to play") with "Included in your plan"; model accessUnavailable true.
     */
    @Test
    void accessCheckFails_showsNotice_andKeepsActionPanel() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Premium", 2, true)));
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID)).thenThrow(new ResourceAccessException("down"));

        MvcResult result = perform(get("/games/5").cookie(new Cookie("gf_token", "T")));
        String html = result.getResponse().getContentAsString();

        assertTrue(html.contains("Access details are unavailable right now."), "notice missing: " + html);
        assertFalse(html.contains("gf-access-list"), "no checklist when the call fails: " + html);
        assertTrue(html.contains("aria-label=\"How to play\""), "action panel missing: " + html);
        assertTrue(html.contains("Included in your plan"), "action panel state missing: " + html);
        assertEquals(Boolean.TRUE, model(result).get("accessUnavailable"));
    }

    // ------------------------------------------------------------------ AC-4: text alternatives

    /**
     * Rule AC-4: each checklist row has a visually-hidden "Passed" or "Not met" that matches the
     * condition, then its label and detail; an Essential subscriber on a Premium game sees the
     * plan row as not met.
     * Sends: GET /games/5 (tier 2) with gf_token=T; an Essential (tier 1) subscription;
     * accessCheck answers TIER_TOO_LOW with PLAN not met ("Essential does not include Premium games").
     * Expects: 200; five li rows; row i's visually-hidden text is "Passed" when condition i passed,
     * else "Not met"; row i contains label i and detail i; the Plan row reads "Not met" and
     * "Essential does not include Premium games".
     */
    @Test
    void checklistRows_haveTextAlternatives() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Essential", 1, true)));
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID))
                .thenReturn(new AccessCheck(PREMIUM_GAME_ID, false, "TIER_TOO_LOW", PLAN_NOT_MET));

        String html = html(get("/games/5").cookie(new Cookie("gf_token", "T")));
        List<String> items = checklistItems(html);

        assertEquals(5, items.size(), "five checklist rows expected: " + html);
        for (int i = 0; i < items.size(); i++) {
            String item = items.get(i);
            AccessCheckCondition condition = PLAN_NOT_MET.get(i);
            String expectedAlternative = "Not met";
            if (condition.passed()) {
                expectedAlternative = "Passed";
            }
            assertEquals(expectedAlternative, hiddenText(item), "text alternative of row " + i + ": " + item);
            assertTrue(item.contains(LABELS.get(i)), "label missing in row " + i + ": " + item);
            assertTrue(item.contains(condition.detail()), "detail missing in row " + i + ": " + item);
        }
        String planRow = items.get(1);
        assertEquals("Not met", hiddenText(planRow));
        assertTrue(planRow.contains("Essential does not include Premium games"), "plan detail missing: " + planRow);
    }

    // ------------------------------------------------------------------ AC-5: more like this

    /**
     * Rule AC-5: "More like this" shows up to 6 games of the first genre, without the game itself.
     * Sends: GET /games/5 signed out; searchGames(null, "Action", null, null, null) returns 8
     * games, game 5 among them.
     * Expects: 200; "More like this"; exactly 6 cover cards (class="gf-card"); none links to /games/5.
     */
    @Test
    void moreLikeThis_showsSixOtherGamesOfTheGenre() throws Exception {
        List<GameSummary> eight = new ArrayList<>();
        for (long id = 1; id <= 8; id++) {
            eight.add(summary(id, "Action Game " + id));
        }
        when(catalogClient.searchGames(null, "Action", null, null, null))
                .thenReturn(new GamePage(eight, 0, 20, 8L, 1));

        String html = html(get("/games/5"));

        int heading = html.indexOf("More like this");
        assertTrue(heading >= 0, "More like this missing: " + html);
        String section = html.substring(heading);
        assertEquals(6, count(section, "class=\"gf-card\""), "six cover cards expected: " + section);
        assertFalse(section.contains("href=\"/games/5\""), "the game itself is not in More like this: " + section);
    }

    /**
     * Rule AC-5: when the search fails, the page renders without "More like this".
     * Sends: GET /games/5 signed out; searchGames throws a ResourceAccessException.
     * Expects: 200; no "More like this".
     */
    @Test
    void moreLikeThis_absentWhenSearchFails() throws Exception {
        when(catalogClient.searchGames(any(), any(), any(), any(), any())).thenThrow(new ResourceAccessException("down"));

        String html = html(get("/games/5"));

        assertFalse(html.contains("More like this"), "no More like this when the search fails: " + html);
    }

    // ------------------------------------------------------------------ AC-6: leaving notice

    /**
     * Rule AC-6 (web part): a leaving-soon game shows the date it leaves, in words.
     * Sends: GET /games/5 signed out; game 5 is leaving soon with leavingOn 2026-12-21.
     * Expects: 200; "Leaves GameFlix on December 21, 2026.".
     */
    @Test
    void leavingGame_showsLeavesNotice() throws Exception {
        when(catalogClient.getGame(PREMIUM_GAME_ID))
                .thenReturn(game(PREMIUM_GAME_ID, "Ember Wastes Run", 2, LocalDate.of(2026, 12, 21)));

        String html = html(get("/games/5"));

        assertTrue(html.contains("Leaves GameFlix on December 21, 2026."), "leaving notice missing: " + html);
    }

    // ------------------------------------------------------------------ AC-9: page structure

    /**
     * Rule AC-9: the rendered page has one h1, no inline style and no script.
     * Sends: GET /games/5 signed in as an included Premium subscriber (the fullest page).
     * Expects: 200; exactly one "<h1"; no "style="; no "<script".
     */
    @Test
    void page_hasOneH1_noInlineStyle_noScript() throws Exception {
        signedInWithProfile();
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(subscription("Premium", 2, true)));
        when(subscriptionClient.accessCheck("T", PREMIUM_GAME_ID))
                .thenReturn(new AccessCheck(PREMIUM_GAME_ID, true, null, ALL_PASSED));

        String html = html(get("/games/5").cookie(new Cookie("gf_token", "T")));

        assertEquals(1, count(html, "<h1"), "exactly one h1 expected: " + html);
        assertFalse(html.contains("style="), "no inline style: " + html);
        assertFalse(html.contains("<script"), "no script: " + html);
    }

    // ------------------------------------------------------------------ helpers

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
    }

    /** Sends the request as a browser would and expects 200. */
    private MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn();
    }

    /** Sends the request as a browser would, expects 200 and returns the HTML. */
    private String html(MockHttpServletRequestBuilder request) throws Exception {
        return perform(request).getResponse().getContentAsString();
    }

    /** @return the model the controller filled for the template */
    private static Map<String, Object> model(MvcResult result) {
        return result.getModelAndView().getModel();
    }

    /**
     * @return each {@code <li ...>...</li>} inside the first element with class gf-access-list,
     * up to its {@code </ul>}; empty when there is no such list
     */
    private static List<String> checklistItems(String html) {
        List<String> items = new ArrayList<>();
        int listStart = html.indexOf("gf-access-list");
        if (listStart < 0) {
            return items;
        }
        int listEnd = html.indexOf("</ul>", listStart);
        String list = html.substring(listStart, listEnd);
        int from = list.indexOf("<li");
        while (from >= 0) {
            int end = list.indexOf("</li>", from);
            items.add(list.substring(from, end));
            from = list.indexOf("<li", end);
        }
        return items;
    }

    /** @return the trimmed text of the first element with class visually-hidden in the snippet, or null */
    private static String hiddenText(String snippet) {
        int classAt = snippet.indexOf("visually-hidden");
        if (classAt < 0) {
            return null;
        }
        int textStart = snippet.indexOf('>', classAt) + 1;
        int textEnd = snippet.indexOf('<', textStart);
        return snippet.substring(textStart, textEnd).trim();
    }

    /** @return how many times the needle occurs in the text */
    private static int count(String text, String needle) {
        int found = 0;
        int from = text.indexOf(needle);
        while (from >= 0) {
            found++;
            from = text.indexOf(needle, from + needle.length());
        }
        return found;
    }

    /** @return an access check with no subscription: SUBSCRIPTION and PLAN not met, no sessions */
    private static AccessCheck noSubscriptionCheck() {
        List<AccessCheckCondition> conditions = List.of(
                new AccessCheckCondition("SUBSCRIPTION", false, "No active subscription"),
                new AccessCheckCondition("PLAN", false, "No plan"),
                new AccessCheckCondition("AVAILABILITY", true, "In the catalog until March 31, 2027"),
                new AccessCheckCondition("REGION", true, "Available in the United States"),
                new AccessCheckCondition("SESSIONS", false, "0 of 0 in use"));
        return new AccessCheck(PREMIUM_GAME_ID, false, "NO_SUBSCRIPTION", conditions);
    }

    /** @return a subscription to the named plan, with or without access */
    private static CurrentSubscription subscription(String planName, int tierRank, boolean hasAccess) {
        return new CurrentSubscription(1L, planName, tierRank, "ACTIVE", "MONTHLY", "USD",
                Instant.parse("2027-01-01T00:00:00Z"), tierRank, hasAccess, null, null, "OK", null);
    }

    /** @return a tier-1 Action card for "More like this" */
    private static GameSummary summary(Long gameId, String title) {
        return new GameSummary(gameId, title, "Short.", "https://placehold.co/400x225", List.of("Action"), 1, false,
                null, null);
    }

    /**
     * @param leavingOn the day the game leaves, or null when it is not leaving soon
     * @return a visible Action game of the given tier with no scheduled tier change
     */
    private static GameDetail game(Long gameId, String title, int tierRequired, LocalDate leavingOn) {
        return new GameDetail(gameId, title, "Short.", "https://placehold.co/400x225",
                List.of("Action"), tierRequired, leavingOn != null, "Long.", "Publisher", "Developer",
                LocalDate.of(2026, 3, 27), List.of("EU", "UK", "US"), null, leavingOn);
    }
}
