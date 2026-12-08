package com.gameflix.web;

import com.gameflix.web.dto.ActiveSession;
import com.gameflix.web.dto.FavoriteGame;
import com.gameflix.web.dto.Invoice;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.PlayedGame;
import com.gameflix.web.dto.ProfileInfo;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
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
 * The redesigned subscriber pages of run 36-account-and-plans (spec.md AC-2 to AC-6; idea.md
 * "Done when" 2 and 4; docs/design/DESIGN.md "Panel", "Page layouts" and "Cover card"): the
 * plans page as three {@code gf-plan} panels, the account page as five panels inside
 * {@code gf-account}, the profile picker's avatar tiles, and the favorites and history pages as
 * grids of cover cards with their empty states.
 *
 * <p>Where it sits: a Spring MVC "slice" test, set up like {@link PlansPageWebTest} but with the
 * five controllers that serve these pages. It starts the controllers, the error advice, the
 * profile check, both interceptors and their registration, and Thymeleaf, with Mockito stand-ins
 * for the three service clients. No server, network or service.
 */
// @WebMvcTest: start only the web layer, with these five controllers.
@WebMvcTest({SubscriptionPageController.class, AccountPageController.class, ProfilePageController.class,
        FavoritePageController.class, HistoryPageController.class})
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class SubscriberPagesDesignTest {

    private static final Long ESSENTIAL_ID = 1L;
    private static final Long PREMIUM_ID = 2L;
    private static final Long ULTIMATE_ID = 3L;
    private static final Long ACCOUNT_ID = 12L;
    private static final Instant STARTED = Instant.parse("2026-12-08T12:00:00Z");

    private static final ProfileInfo DEBRA = new ProfileInfo(40L, "Debra", "avatar-1");
    private static final ProfileInfo KID = new ProfileInfo(41L, "Kid", "avatar-3");

    // An available favorite and one whose game has left the catalog.
    private static final FavoriteGame EMBER_FAVORITE = new FavoriteGame(5L, "Ember Wastes Run", "Short.",
            "https://placehold.co/400x225", List.of("Action"), 1, false, true);
    private static final FavoriteGame GONE_FAVORITE = new FavoriteGame(6L, "Gone Game", "Short.",
            "https://placehold.co/400x225", List.of("Puzzle"), 2, false, false);

    // A game played twice that is still available, and one played three times that has left.
    private static final PlayedGame EMBER_PLAYED = new PlayedGame(5L, "Ember Wastes Run", "https://placehold.co/400x225",
            Instant.parse("2026-12-08T12:00:00Z"), 2, true);
    private static final PlayedGame GONE_PLAYED = new PlayedGame(6L, "Gone Game", "https://placehold.co/400x225",
            Instant.parse("2026-12-01T09:30:00Z"), 3, false);

    // The five account panel headings, in the order of spec.md "Account /account".
    private static final List<String> ACCOUNT_HEADINGS = List.of("Plan", "Billing history", "Sessions", "Security", "Privacy");

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptors and controllers.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    SubscriberPagesDesignTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ AC-2 plans

    /**
     * Run 36, AC-2 (idea.md "Done when" 2; spec.md "Plans /plans"). Rule: the plans page is a
     * {@code div.gf-plans} holding one {@code section.gf-panel.gf-plan} per plan.
     * Sends: GET /plans with gf_token=T; plans Essential (1), Premium (2), Ultimate (3) in EUR; an
     * ACTIVE Premium subscription.
     * Expects: 200; an element with class gf-plans; exactly three section tags with the classes
     * gf-panel and gf-plan.
     */
    @Test
    void plans_areThreeGfPlanPanels() throws Exception {
        givenPlans();
        when(subscriptionClient.currentSubscription("T"))
                .thenReturn(Optional.of(PlanChangePagesTest.premiumSubscription(null)));

        String html = page("/plans");

        assertTrue(hasElementWithClass(html, "div", "gf-plans"), "div.gf-plans missing: " + html);
        int planPanels = 0;
        for (String tag : openingTags(html, "section")) {
            List<String> classes = classesOf(tag);
            if (classes.contains("gf-plan") && classes.contains("gf-panel")) {
                planPanels = planPanels + 1;
            }
        }
        assertEquals(3, planPanels, "expected three section.gf-panel.gf-plan: " + html);
    }

    /**
     * Run 36, AC-2 (idea.md "Behavior" example). Rule: for a Premium subscriber the Premium panel
     * has gf-plan-current and "Current plan"; Ultimate offers "Upgrade to Ultimate"; Essential
     * offers "Switch at renewal"; the other panels are not marked current.
     * Sends: GET /plans with gf_token=T; the three plans in EUR; ACTIVE Premium, no pending change.
     * Expects: Premium's section tag has class gf-plan-current and its panel says "Current plan";
     * neither other section has gf-plan-current or "Current plan"; Ultimate's panel says "Upgrade
     * to Ultimate"; Essential's panel says "Switch at renewal".
     */
    @Test
    void plans_premiumSubscriber_marksPremiumCurrent() throws Exception {
        givenPlans();
        when(subscriptionClient.currentSubscription("T"))
                .thenReturn(Optional.of(PlanChangePagesTest.premiumSubscription(null)));

        String html = page("/plans");

        String premium = planPanel(html, PREMIUM_ID);
        String ultimate = planPanel(html, ULTIMATE_ID);
        String essential = planPanel(html, ESSENTIAL_ID);
        assertTrue(classesOf(firstTagOf(premium)).contains("gf-plan-current"), "Premium lacks gf-plan-current: " + premium);
        assertTrue(premium.contains("Current plan"), "Premium lacks \"Current plan\": " + premium);
        assertFalse(classesOf(firstTagOf(ultimate)).contains("gf-plan-current"), "Ultimate must not be current");
        assertFalse(classesOf(firstTagOf(essential)).contains("gf-plan-current"), "Essential must not be current");
        assertFalse(ultimate.contains("Current plan"), "Ultimate must not say Current plan");
        assertFalse(essential.contains("Current plan"), "Essential must not say Current plan");
        assertTrue(ultimate.contains("Upgrade to Ultimate"), "\"Upgrade to Ultimate\" missing: " + ultimate);
        assertTrue(essential.contains("Switch at renewal"), "\"Switch at renewal\" missing: " + essential);
    }

    /**
     * Run 36, AC-2 (spec.md "Plans /plans": includes line, sessions line, price lines). Rule: each
     * panel names the plans it includes (every plan at or below its tier, joined by ", " and
     * " and "), the sessions at once, and the prices in the account's currency.
     * Sends: GET /plans with gf_token=T; the three plans in EUR; ACTIVE Premium.
     * Expects: Premium's panel has "Includes Essential and Premium games", "2 people at once",
     * "14.99 EUR per month" and "149.99 EUR per year"; Essential's has "Includes Essential games";
     * Ultimate's has "Includes Essential, Premium and Ultimate games"; no "USD" in any panel.
     */
    @Test
    void plans_showIncludesLineSessionsAndEurPrices() throws Exception {
        givenPlans();
        when(subscriptionClient.currentSubscription("T"))
                .thenReturn(Optional.of(PlanChangePagesTest.premiumSubscription(null)));

        String html = page("/plans");

        String premium = text(planPanel(html, PREMIUM_ID));
        String essential = text(planPanel(html, ESSENTIAL_ID));
        String ultimate = text(planPanel(html, ULTIMATE_ID));
        assertTrue(premium.contains("Includes Essential and Premium games"), "includes line missing: " + premium);
        assertTrue(essential.contains("Includes Essential games"), "Essential includes line missing: " + essential);
        assertTrue(ultimate.contains("Includes Essential, Premium and Ultimate games"),
                "Ultimate includes line missing: " + ultimate);
        assertTrue(premium.contains("2 people at once"), "sessions line missing: " + premium);
        assertTrue(premium.contains("14.99 EUR per month"), "monthly EUR price missing: " + premium);
        assertTrue(premium.contains("149.99 EUR per year"), "annual EUR price missing: " + premium);
        assertFalse(premium.contains("USD") || essential.contains("USD") || ultimate.contains("USD"),
                "prices must be in the account's currency (EUR)");
    }

    // ------------------------------------------------------------------ AC-3 account

    /**
     * Run 36, AC-3 (idea.md "Done when" 2; spec.md "Account /account"). Rule: inside
     * {@code div.gf-account} come five {@code section.gf-panel}, each labelled by its h2, with the
     * headings Plan, Billing history, Sessions, Security, Privacy in that order.
     * Sends: GET /account with gf_token=T; account 12 (region US), no profile selected, profile
     * Kid; ACTIVE Premium; one invoice; one active session.
     * Expects: 200; a div with class gf-account; the first five h2 after it read exactly Plan,
     * Billing history, Sessions, Security, Privacy; each h2 is inside a section with class gf-panel
     * whose aria-labelledby is the h2's id, and that section starts after the gf-account div.
     */
    @Test
    void account_hasFivePanelsInOrder() throws Exception {
        givenAccount();

        String html = page("/account");

        int accountStart = indexOfElementWithClass(html, "div", "gf-account");
        assertTrue(accountStart >= 0, "div.gf-account missing: " + html);
        Matcher headings = Pattern.compile("<h2\\b([^>]*)>(.*?)</h2>", Pattern.DOTALL).matcher(html);
        List<String> found = new ArrayList<>();
        int searchFrom = accountStart;
        while (found.size() < ACCOUNT_HEADINGS.size() && headings.find(searchFrom)) {
            String attributes = headings.group(1);
            String headingText = text(headings.group(2));
            found.add(headingText);
            // The section that holds this heading: the last <section before it.
            int sectionStart = html.lastIndexOf("<section", headings.start());
            assertTrue(sectionStart > accountStart, "\"" + headingText + "\" is not in a section inside gf-account");
            String sectionTag = firstTagOf(html.substring(sectionStart));
            assertTrue(classesOf(sectionTag).contains("gf-panel"), "\"" + headingText + "\" section lacks gf-panel: " + sectionTag);
            String id = attributeOf(attributes, "id");
            assertTrue(id != null, "h2 \"" + headingText + "\" needs an id for aria-labelledby");
            assertTrue(sectionTag.contains("aria-labelledby=\"" + id + "\""),
                    "\"" + headingText + "\" section must be aria-labelledby its h2: " + sectionTag);
            searchFrom = headings.end();
        }
        assertEquals(ACCOUNT_HEADINGS, found, "account panel headings (in order)");
    }

    /**
     * Run 36, AC-3 (spec.md "Account /account": Plan panel keeps the details list). Rule: the Plan
     * panel still shows the account's region, the word "Region" followed by its value.
     * Sends: GET /account with gf_token=T; account 12 with region US.
     * Expects: the page text (tags removed, spaces collapsed) contains "Region US".
     */
    @Test
    void account_showsRegionThenValue() throws Exception {
        givenAccount();

        String html = page("/account");

        assertTrue(text(html).contains("Region US"), "\"Region\" followed by \"US\" missing: " + text(html));
    }

    // ------------------------------------------------------------------ AC-4 profiles

    /**
     * Run 36, AC-4 (idea.md "Done when" 2; spec.md "Profiles /profiles"). Rule: the picker is
     * {@code main.gf-narrow-wide.gf-picker} with one list item per profile, each a POST form whose
     * button holds the large avatar ({@code avatar-lg}) and the name.
     * Sends: GET /profiles with gf_token=T; account 12 with Debra (40) and Kid (41), none selected.
     * Expects: 200; the main tag has classes gf-picker and gf-narrow-wide; "Who's playing?"; after
     * gf-picker exactly two list items, one holding a button, "avatar-lg" and "Debra", the other a
     * button, "avatar-lg" and "Kid".
     */
    @Test
    void profiles_pickerHasAvatarTilesWithNames() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 2));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA, KID));

        String html = page("/profiles");

        String mainTag = firstTagOf(html.substring(html.indexOf("<main")));
        assertTrue(classesOf(mainTag).contains("gf-picker"), "main needs gf-picker: " + mainTag);
        assertTrue(classesOf(mainTag).contains("gf-narrow-wide"), "main needs gf-narrow-wide: " + mainTag);
        assertTrue(html.contains("Who's playing?"), "heading missing");
        String picker = html.substring(html.indexOf("<main"), html.indexOf("</main>"));
        List<String> tiles = listItems(picker);
        assertEquals(2, tiles.size(), "one tile per profile: " + picker);
        assertTile(tiles.get(0), "Debra");
        assertTile(tiles.get(1), "Kid");
    }

    // ------------------------------------------------------------------ AC-5 favorites

    /**
     * Run 36, AC-5 (idea.md "Done when" 2; spec.md "Favorites /favorites"). Rule: favorites are a
     * {@code div.gf-grid} of cover cards; an available game is a gf-card linking to its page with a
     * Remove form; an unavailable one says "No longer available", has no link to its page, and
     * keeps its Remove form.
     * Sends: GET /favorites with gf_token=T; profile 40 selected; Ember (5, available) and Gone Game
     * (6, unavailable).
     * Expects: 200; a div with class gf-grid; two article tags with class gf-card; href="/games/5";
     * no href="/games/6"; "No longer available"; POST forms to /favorites/5/remove and
     * /favorites/6/remove.
     */
    @Test
    void favorites_availableAndGoneAreCoverCards() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of(EMBER_FAVORITE, GONE_FAVORITE));

        String html = page("/favorites");

        assertTrue(hasElementWithClass(html, "div", "gf-grid"), "div.gf-grid missing: " + html);
        assertEquals(2, countElementsWithClass(html, "article", "gf-card"), "expected two gf-card articles: " + html);
        assertTrue(html.contains("href=\"/games/5\""), "the available card must link to /games/5");
        assertFalse(html.contains("href=\"/games/6\""), "the unavailable card must not link to its page");
        assertTrue(html.contains("No longer available"), "\"No longer available\" missing");
        assertPostForm(html, "/favorites/5/remove");
        assertPostForm(html, "/favorites/6/remove");
    }

    /**
     * Run 36, AC-5 (idea.md "Done when" 4). Rule: with no favorites the page says so in one line
     * and links to the catalog with "Browse games".
     * Sends: GET /favorites with gf_token=T; profile 40; no favorites.
     * Expects: 200; "No favorites yet."; a link with href="/" whose text is "Browse games"; no
     * gf-card.
     */
    @Test
    void favorites_emptyStateLinksToBrowse() throws Exception {
        signedInWithProfile();
        when(catalogClient.listFavorites("T")).thenReturn(List.of());

        String html = page("/favorites");

        assertTrue(html.contains("No favorites yet."), "empty state missing: " + html);
        assertTrue(hasBrowseGamesLink(html), "a \"Browse games\" link to / is missing: " + html);
        assertEquals(0, countElementsWithClass(html, "article", "gf-card"), "no cards when empty");
    }

    // ------------------------------------------------------------------ AC-6 history

    /**
     * Run 36, AC-6 (spec.md "History /history"). Rule: history is the same grid of cover cards,
     * each with "Last played {date}" and how many times it was played; a gone game says "No longer
     * available" and has no link to its page.
     * Sends: GET /history with gf_token=T; profile 40; Ember (played twice, Dec 8, 2026, available)
     * and Gone Game (three times, Dec 1, 2026, unavailable).
     * Expects: 200; div.gf-grid; two gf-card articles; "Last played Dec 8, 2026"; "Played 2 times";
     * "Last played Dec 1, 2026"; "Played 3 times"; "No longer available"; href="/games/5"; no
     * href="/games/6".
     */
    @Test
    void history_cardsShowLastPlayedAndCount() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of(EMBER_PLAYED, GONE_PLAYED));

        String html = page("/history");

        assertTrue(hasElementWithClass(html, "div", "gf-grid"), "div.gf-grid missing: " + html);
        assertEquals(2, countElementsWithClass(html, "article", "gf-card"), "expected two gf-card articles: " + html);
        String pageText = text(html);
        assertTrue(pageText.contains("Last played Dec 8, 2026"), "\"Last played\" note missing: " + pageText);
        assertTrue(pageText.contains("Played 2 times"), "\"Played 2 times\" missing");
        assertTrue(pageText.contains("Last played Dec 1, 2026"), "gone game's \"Last played\" missing");
        assertTrue(pageText.contains("Played 3 times"), "gone game's count missing");
        assertTrue(pageText.contains("No longer available"), "\"No longer available\" missing");
        assertTrue(html.contains("href=\"/games/5\""), "the available card must link to /games/5");
        assertFalse(html.contains("href=\"/games/6\""), "the unavailable card must not link to its page");
    }

    /**
     * Run 36, AC-6 (idea.md "Done when" 4). Rule: with no history the page says "Nothing played
     * yet." and links to the catalog with "Browse games".
     * Sends: GET /history with gf_token=T; profile 40; empty history.
     * Expects: 200; "Nothing played yet."; a link with href="/" whose text is "Browse games".
     */
    @Test
    void history_emptyStateLinksToBrowse() throws Exception {
        signedInWithProfile();
        when(catalogClient.listHistory("T")).thenReturn(List.of());

        String html = page("/history");

        assertTrue(html.contains("Nothing played yet."), "empty state missing: " + html);
        assertTrue(hasBrowseGamesLink(html), "a \"Browse games\" link to / is missing: " + html);
    }

    // ------------------------------------------------------------------ helpers

    /** Stubs the three seeded plans in EUR for gf_token=T. */
    private void givenPlans() {
        List<PlanInfo> plans = List.of(
                new PlanInfo(ESSENTIAL_ID, "Essential", 1, new BigDecimal("9.99"), new BigDecimal("99.99"), "EUR", 1),
                new PlanInfo(PREMIUM_ID, "Premium", 2, new BigDecimal("14.99"), new BigDecimal("149.99"), "EUR", 2),
                new PlanInfo(ULTIMATE_ID, "Ultimate", 3, new BigDecimal("19.99"), new BigDecimal("199.99"), "EUR", 4));
        when(subscriptionClient.listPlans("T")).thenReturn(plans);
    }

    /** Stubs what GET /account reads: /me (region US), Kid, ACTIVE Premium, one session, one invoice. */
    private void givenAccount() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(KID));
        when(subscriptionClient.currentSubscription("T")).thenReturn(Optional.of(AccountCancelPagesTest.active()));
        when(subscriptionClient.listSessions("T")).thenReturn(List.of(new ActiveSession(11L, 5L, "Ember Wastes Run",
                STARTED, STARTED.plusSeconds(60), 41L, "Chrome on macOS")));
        when(subscriptionClient.listInvoices("T")).thenReturn(List.of(
                new Invoice(3L, "INITIAL", new BigDecimal("14.99"), "EUR", "PAID", STARTED)));
    }

    /** Makes gf_token=T belong to account 12 with profile 40 (Debra) selected. */
    private void signedInWithProfile() {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(40L, 1));
        when(authClient.listProfiles("T", ACCOUNT_ID)).thenReturn(List.of(DEBRA));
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

    /**
     * One plan's panel: from the section tag labelled by {@code plan-<id>} to its closing tag.
     *
     * @param html   the page
     * @param planId the plan
     * @return that panel's HTML, starting with its {@code <section} tag
     */
    private static String planPanel(String html, Long planId) {
        int label = html.indexOf("aria-labelledby=\"plan-" + planId + "\"");
        assertTrue(label >= 0, "no section aria-labelledby=\"plan-" + planId + "\": " + html);
        int start = html.lastIndexOf("<section", label);
        int end = html.indexOf("</section>", label);
        assertTrue(start >= 0 && end > start, "panel of plan " + planId + " is not a closed section");
        return html.substring(start, end);
    }

    /**
     * @param html some HTML
     * @param name a tag name such as section
     * @return every opening tag with that name
     */
    private static List<String> openingTags(String html, String name) {
        List<String> found = new ArrayList<>();
        Matcher matcher = Pattern.compile("<" + name + "\\b[^>]*>").matcher(html);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    /** @return the first opening tag in the HTML, from its {@code <} to its {@code >} */
    private static String firstTagOf(String html) {
        int start = html.indexOf('<');
        int end = html.indexOf('>', start);
        return html.substring(start, end + 1);
    }

    /**
     * @param tag an opening tag
     * @return the words of its class attribute (empty when it has none)
     */
    private static List<String> classesOf(String tag) {
        String value = attributeOf(tag, "class");
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.asList(value.trim().split("\\s+"));
    }

    /**
     * @param tag  an opening tag, or the attribute part of one
     * @param name the attribute
     * @return its value, or null when the tag does not have it
     */
    private static String attributeOf(String tag, String name) {
        Matcher matcher = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(" " + tag);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /** @return where the first element with this tag name and class word starts, or -1 */
    private static int indexOfElementWithClass(String html, String name, String className) {
        Matcher matcher = Pattern.compile("<" + name + "\\b[^>]*>").matcher(html);
        while (matcher.find()) {
            if (classesOf(matcher.group()).contains(className)) {
                return matcher.start();
            }
        }
        return -1;
    }

    /** @return true when an element with this tag name has this class word */
    private static boolean hasElementWithClass(String html, String name, String className) {
        return indexOfElementWithClass(html, name, className) >= 0;
    }

    /** @return how many elements with this tag name have this class word */
    private static int countElementsWithClass(String html, String name, String className) {
        int count = 0;
        for (String tag : openingTags(html, name)) {
            if (classesOf(tag).contains(className)) {
                count = count + 1;
            }
        }
        return count;
    }

    /**
     * @param html some HTML
     * @return the HTML of each {@code <li>} element, from its opening tag to its closing tag
     */
    private static List<String> listItems(String html) {
        List<String> items = new ArrayList<>();
        Matcher matcher = Pattern.compile("<li\\b[^>]*>(.*?)</li>", Pattern.DOTALL).matcher(html);
        while (matcher.find()) {
            items.add(matcher.group());
        }
        return items;
    }

    /** Checks that a picker tile holds a button with the large avatar and the profile's name. */
    private static void assertTile(String tile, String name) {
        assertTrue(tile.contains("<button"), "tile for " + name + " needs a button: " + tile);
        assertTrue(tile.contains("avatar-lg"), "tile for " + name + " needs avatar-lg: " + tile);
        assertTrue(text(tile).contains(name), "tile for " + name + " needs the name: " + tile);
    }

    /** @return true when the HTML has a link to / whose text is "Browse games" */
    private static boolean hasBrowseGamesLink(String html) {
        for (String link : elements(html, "a")) {
            String tag = firstTagOf(link);
            if ("/".equals(attributeOf(tag, "href")) && text(link).equals("Browse games")) {
                return true;
            }
        }
        return false;
    }

    /** @return each element with this tag name, from its opening tag to its closing tag */
    private static List<String> elements(String html, String name) {
        List<String> found = new ArrayList<>();
        Matcher matcher = Pattern.compile("<" + name + "\\b[^>]*>.*?</" + name + ">", Pattern.DOTALL).matcher(html);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    /** Checks that the HTML has a POST form with this action. */
    private static void assertPostForm(String html, String action) {
        for (String tag : openingTags(html, "form")) {
            if (tag.contains("action=\"" + action + "\"")) {
                assertTrue(tag.toLowerCase().contains("method=\"post\""), "the form to " + action + " must be a POST");
                return;
            }
        }
        throw new AssertionError("form to " + action + " missing: " + html);
    }

    /**
     * @param html some HTML
     * @return its visible text: tags removed, runs of spaces and line breaks turned into one space
     */
    private static String text(String html) {
        String withoutTags = html.replaceAll("<[^>]+>", " ");
        return withoutTags.replaceAll("\\s+", " ").trim();
    }
}
