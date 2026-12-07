package com.gameflix.web;

import com.gameflix.web.dto.AdminGameDetail;
import com.gameflix.web.dto.AdminGamePage;
import com.gameflix.web.dto.AdminGameSummary;
import com.gameflix.web.dto.TierEntry;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The administrator's catalog pages and the "Admin" navigation link (run 20-admin-catalog,
 * spec.md AC-6; idea.md "Behavior" (pages) and "Done when" 6; docs/SPEC-R2.md sections 8.3 and
 * 8.4; REQ-ADM-001 to 003, 007 to 016).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link AdminPageController}, the error
 * advice (which adds {@code signedIn}, {@code currentProfile} and {@code isAdmin} to every page),
 * the profile check, both interceptors and their registration, and Thymeleaf, with Mockito
 * stand-ins for the three service clients. It sends requests through MockMvc and reads the HTML.
 * No server, network or service.
 */
// @WebMvcTest(AdminPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AdminPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AdminPagesWebTest {

    // Reads the JSON body of a hand-made exception, as RestClient would for a real one.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // The seeded administrator and an ordinary user, as GET /api/users/me describes them.
    private static final UserProfile ADMIN = new UserProfile(1L, "admin", "admin@gameflix.test", "ADMIN", "US",
            false, null, 0);
    private static final UserProfile USER = new UserProfile(12L, "debra_s", "debra@example.test", "USER", "US",
            false, null, 1);

    // One schedule entry that took effect long ago and one far in the future.
    private static final TierEntry EFFECTIVE_ENTRY = new TierEntry(30L, 2, Instant.parse("2000-01-01T00:00:00Z"));
    private static final TierEntry FUTURE_ENTRY = new TierEntry(31L, 1, Instant.parse("2099-01-15T00:00:00Z"));

    // The example game of idea.md, as GET /api/v1/admin/games/7 returns it.
    private static final AdminGameDetail FROST_HARBOR = new AdminGameDetail(7L, "Frost Harbor", "frost-harbor",
            "A quiet puzzle.", "A quiet puzzle in a frozen port.", "Northwind", "Northwind Studio",
            LocalDate.of(2026, 11, 1), "https://placehold.co/400x225", List.of("Puzzle"), List.of("EU", "US"),
            Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-12-31T00:00:00Z"), "DRAFT", 2,
            List.of(EFFECTIVE_ENTRY, FUTURE_ENTRY));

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
    AdminPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ who may see the pages

    /**
     * Rule AC-6 (idea.md "Done when" 6; SPEC-R2 8.3): an ordinary user gets the 404 page.
     * Sends: GET /admin/games with gf_token=T where me("T") has role USER.
     * Expects: 404; "We could not find that page."; the admin list is never fetched.
     */
    @Test
    void adminGames_forUser_isThe404Page() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        String html = mockMvc.perform(get("/admin/games").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("We could not find that page."), "the 404 page: " + html);
        verify(catalogClient, never()).adminListGames(anyString(), anyInt());
    }

    /**
     * Rule AC-6 (SPEC-R2 8.3): every admin page is the 404 page for an ordinary user.
     * Sends: GET /admin, /admin/games/new and /admin/games/7 with a USER token.
     * Expects: 404 for each.
     */
    @Test
    void otherAdminPages_forUser_are404() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        for (String path : List.of("/admin", "/admin/games/new", "/admin/games/7")) {
            mockMvc.perform(get(path).cookie(token()).accept(MediaType.TEXT_HTML))
                    .andExpect(status().isNotFound());
        }
    }

    /**
     * Rule AC-6: an ordinary user cannot change a game through the form posts either.
     * Sends: POST /admin/games/7/status (status PUBLISHED) with a USER token.
     * Expects: 404; adminChangeStatus never called.
     */
    @Test
    void statusPost_forUser_is404AndChangesNothing() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        mockMvc.perform(post("/admin/games/7/status").cookie(token()).param("status", "PUBLISHED"))
                .andExpect(status().isNotFound());

        verify(catalogClient, never()).adminChangeStatus(anyString(), eq(7L), anyString());
    }

    /**
     * Rule AC-6 (run 20 review): every other admin form post is also the 404 page for an ordinary
     * user, and changes nothing.
     * Sends: POST to the edit, delist, add-tier, change-tier and delete-tier paths with a USER token.
     * Expects: 404 for each; no CatalogClient admin call.
     */
    @Test
    void otherAdminPosts_forUser_are404AndChangeNothing() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        mockMvc.perform(post("/admin/games/7").cookie(token()).param("title", "X")).andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/games/7/delist").cookie(token()).param("confirm", "yes"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/games/7/tier-schedule").cookie(token())
                .param("tierRank", "1").param("effectiveFrom", "2030-01-01T00:00")).andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/tier-schedule/31").cookie(token()).param("gameId", "7")
                .param("tierRank", "1").param("effectiveFrom", "2030-01-01T00:00")).andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/tier-schedule/31/delete").cookie(token()).param("gameId", "7"))
                .andExpect(status().isNotFound());

        verify(catalogClient, never()).adminUpdateGame(anyString(), anyLong(), anyMap());
        verify(catalogClient, never()).adminDelist(anyString(), anyLong());
        verify(catalogClient, never()).adminAddTierEntry(anyString(), anyLong(), anyInt(), any());
        verify(catalogClient, never()).adminUpdateTierEntry(anyString(), anyLong(), anyInt(), any());
        verify(catalogClient, never()).adminDeleteTierEntry(anyString(), anyLong());
    }

    /**
     * Rule (SPEC-R2 8.3, run 20 review): a malformed request does not reveal that admin pages
     * exist: an ordinary user still gets the 404 page, and a visitor the sign-in page.
     * Sends: GET /admin/games/abc and POST /admin/games/7/status without "status", with a USER
     * token, then the same POST with no cookie.
     * Expects: 404, 404, then a redirect to /login (never 400).
     */
    @Test
    void malformedAdminRequests_areStill404OrSignIn() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        mockMvc.perform(get("/admin/games/abc").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/games/7/status").cookie(token())).andExpect(status().isNotFound());
        mockMvc.perform(post("/admin/games/7/status"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    /**
     * Rule (spec.md "Delist with a confirmation", run 20 review): Delist needs the confirmation box.
     * Sends: POST /admin/games/7/delist with an ADMIN token and no "confirm".
     * Expects: a redirect to /admin/games/7?delistNeedsConfirm; adminDelist never called.
     */
    @Test
    void delist_withoutConfirmation_changesNothing() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/games/7/delist").cookie(token()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/games/7?delistNeedsConfirm"));

        verify(catalogClient, never()).adminDelist(anyString(), anyLong());
    }

    /**
     * Rule (SPEC-R2 8.4: field-level errors; run 20 review): a malformed license end is shown under
     * License end, not License start.
     * Sends: POST /admin/games with an ADMIN token and licenseEnd "next year".
     * Expects: the form again; the licenseEnd input is is-invalid; licenseStart is not;
     * adminCreateGame never called.
     */
    @Test
    void createGame_badLicenseEnd_marksLicenseEnd() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));

        String html = mockMvc.perform(createPost("next year"))
                .andReturn().getResponse().getContentAsString();

        assertTrue(Pattern.compile("<input[^>]*id=\"licenseEnd\"[^>]*is-invalid|<input[^>]*is-invalid[^>]*id=\"licenseEnd\"")
                .matcher(html).find(), "licenseEnd is marked invalid: " + html);
        assertFalse(Pattern.compile("<input[^>]*id=\"licenseStart\"[^>]*is-invalid|<input[^>]*is-invalid[^>]*id=\"licenseStart\"")
                .matcher(html).find(), "licenseStart is not marked");
        verify(catalogClient, never()).adminCreateGame(anyString(), anyMap());
    }

    /**
     * Rule (spec.md contract): a visitor who is not signed in is sent to sign in.
     * Sends: GET /admin/games with no cookie.
     * Expects: a redirect to /login.
     */
    @Test
    void adminGames_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(get("/admin/games").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    // ------------------------------------------------------------------ navigation

    /**
     * Rule AC-6 (idea.md "Behavior", pages): "Admin" is in the navigation for an administrator.
     * Sends: GET /admin with gf_token=T where me("T") has role ADMIN.
     * Expects: 200; the header contains a link href="/admin" labelled "Admin"; the page links to
     * /admin/games; landmarks; no "<script".
     */
    @Test
    void adminIndex_forAdmin_hasAdminInTheNavigation() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        String html = page("/admin");

        String header = header(html);
        assertTrue(header.contains("href=\"/admin\""), "Admin link missing from the navigation: " + header);
        assertTrue(header.contains("Admin"), "Admin label missing from the navigation");
        assertTrue(html.contains("href=\"/admin/games\""), "/admin links to the games page");
        assertLandmarks(html);
    }

    /**
     * Rule (run 21-admin-accounts, spec.md "Templates"): the administration index links to the
     * account search.
     * Sends: GET /admin with gf_token=T where me("T") has role ADMIN.
     * Expects: 200; the page contains href="/admin/accounts".
     */
    @Test
    void adminIndex_linksToAccounts() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        String html = page("/admin");

        assertTrue(html.contains("href=\"/admin/accounts\""), "/admin links to the accounts page: " + html);
    }

    /**
     * Rule (run 22-audit-viewer, spec.md "Template"): the administration index links to the
     * audit page.
     * Sends: GET /admin with gf_token=T where me("T") has role ADMIN.
     * Expects: 200; the page contains href="/admin/audit".
     */
    @Test
    void adminIndex_linksToAudit() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        String html = page("/admin");

        assertTrue(html.contains("href=\"/admin/audit\""), "/admin links to the audit page: " + html);
    }

    /**
     * Rule AC-6: an ordinary user's navigation has no "Admin" link.
     * Sends: GET /admin/games with a USER token (the 404 page, which has the navigation).
     * Expects: the header has no href="/admin".
     */
    @Test
    void navigation_forUser_hasNoAdminLink() throws Exception {
        when(authClient.me("T")).thenReturn(USER);

        String html = mockMvc.perform(get("/admin/games").cookie(token()).accept(MediaType.TEXT_HTML))
                .andReturn().getResponse().getContentAsString();

        assertFalse(header(html).contains("href=\"/admin\""), "no Admin link for a USER: " + html);
    }

    // ------------------------------------------------------------------ the list

    /**
     * Rule AC-6 (SPEC-R2 8.3): an administrator sees every game with its status, a link to each
     * game and a "New game" link.
     * Sends: GET /admin/games with an ADMIN token; adminListGames returns Frost Harbor (DRAFT).
     * Expects: 200; "Frost Harbor", "frost-harbor", "DRAFT"; href="/admin/games/7";
     * "New game" linking to /admin/games/new; landmarks; no "<script".
     */
    @Test
    void adminGames_forAdmin_listsGamesWithStatus() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        AdminGameSummary summary = new AdminGameSummary(7L, "Frost Harbor", "frost-harbor", "DRAFT",
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-12-31T00:00:00Z"), 2);
        when(catalogClient.adminListGames(eq("T"), anyInt())).thenReturn(new AdminGamePage(List.of(summary), 0, 20, 1, 1));

        String html = page("/admin/games");

        assertTrue(html.contains("Frost Harbor"), "title missing: " + html);
        assertTrue(html.contains("frost-harbor"), "slug missing");
        assertTrue(html.contains("DRAFT"), "status missing");
        assertTrue(html.contains("href=\"/admin/games/7\""), "link to the game missing");
        assertTrue(html.contains("New game"), "New game link text missing");
        assertTrue(html.contains("href=\"/admin/games/new\""), "New game link missing");
        assertTrue(header(html).contains("href=\"/admin\""), "Admin link in the navigation for an ADMIN");
        assertLandmarks(html);
    }

    // ------------------------------------------------------------------ create

    /**
     * Rule (SPEC-R2 8.3/8.4): the create form has a label for every input it is checked for.
     * Sends: GET /admin/games/new with an ADMIN token.
     * Expects: 200; inputs named title and slug, each with a label for its id; a POST form to
     * /admin/games; landmarks; no "<script".
     */
    @Test
    void newGameForm_hasLabelledInputs() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));

        String html = page("/admin/games/new");

        assertLabelled(html, "title");
        assertLabelled(html, "slug");
        assertTrue(html.contains("action=\"/admin/games\""), "the form posts to /admin/games");
        assertTrue(html.toLowerCase().contains("method=\"post\""), "the form is a POST form");
        assertLandmarks(html);
    }

    /**
     * Rule (spec.md contract): a created game redirects to its page.
     * Sends: POST /admin/games with an ADMIN token and the example fields; adminCreateGame
     * returns game 7.
     * Expects: a redirect to /admin/games/7?created.
     */
    @Test
    void createGame_success_redirectsToTheGame() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.adminCreateGame(eq("T"), anyMap())).thenReturn(FROST_HARBOR);

        mockMvc.perform(createPost())
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/games/7?created"));
    }

    /**
     * Rule AC-3 shown on the page (spec.md contract): a duplicate slug shows the form again with
     * the service's message.
     * Sends: POST /admin/games with an ADMIN token; adminCreateGame throws 409
     * {"message":"That slug is already in use"}.
     * Expects: the form again (no redirect) containing "That slug is already in use"; no "<script".
     */
    @Test
    void createGame_duplicateSlug_showsTheMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));
        when(catalogClient.adminCreateGame(eq("T"), anyMap()))
                .thenThrow(clientError(HttpStatus.CONFLICT, "{\"message\":\"That slug is already in use\"}"));

        String html = mockMvc.perform(createPost())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("That slug is already in use"), "the service's message: " + html);
        assertTrue(html.contains("name=\"slug\""), "the form is shown again");
        assertFalse(html.contains("<script"), "no JavaScript");
    }

    /**
     * Rule (SPEC-R2 8.4: field-level errors): a 400 with field errors marks the slug field invalid.
     * Sends: POST /admin/games with an ADMIN token; adminCreateGame throws 400
     * {"message":"Invalid input","errors":{"slug":"must match the slug pattern"}}.
     * Expects: the form again; the slug input has class is-invalid; the field's message is shown.
     */
    @Test
    void createGame_invalidSlug_marksTheSlugField() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));
        when(catalogClient.adminCreateGame(eq("T"), anyMap())).thenThrow(clientError(HttpStatus.BAD_REQUEST,
                "{\"message\":\"Invalid input\",\"errors\":{\"slug\":\"must match the slug pattern\"}}"));

        String html = mockMvc.perform(createPost())
                .andReturn().getResponse().getContentAsString();

        String slugInput = inputTag(html, "slug");
        assertTrue(slugInput.contains("is-invalid"), "the slug field is marked invalid: " + slugInput);
        assertTrue(html.contains("must match the slug pattern"), "the field's message is shown");
    }

    // ------------------------------------------------------------------ edit

    /**
     * Rule (SPEC-R2 8.3): a game's page has the edit form, Publish and Archive, Delist, and the
     * tier schedule with an add form; only the future entry can be changed or removed.
     * Sends: GET /admin/games/7 with an ADMIN token; adminGetGame returns Frost Harbor with an
     * entry in effect since 2000 (30) and one in 2099 (31).
     * Expects: 200; the title in a labelled input; a POST form to /admin/games/7; status forms to
     * /admin/games/7/status with PUBLISHED and ARCHIVED; a form to /admin/games/7/delist; a form
     * to /admin/games/7/tier-schedule; forms for entry 31 (/admin/tier-schedule/31 and
     * /admin/tier-schedule/31/delete) but no delete form for entry 30; landmarks; no "<script".
     */
    @Test
    void gamePage_hasEditStatusDelistAndSchedule() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);
        when(catalogClient.listGenres()).thenReturn(List.of("Action", "Puzzle"));
        when(catalogClient.adminGetGame("T", 7L)).thenReturn(FROST_HARBOR);

        String html = page("/admin/games/7");

        assertTrue(html.contains("Frost Harbor"), "title missing: " + html);
        assertLabelled(html, "title");
        assertTrue(html.contains("action=\"/admin/games/7\""), "edit form missing");
        assertTrue(html.contains("action=\"/admin/games/7/status\""), "status form missing");
        assertTrue(html.contains("value=\"PUBLISHED\""), "Publish button missing");
        assertTrue(html.contains("value=\"ARCHIVED\""), "Archive button missing");
        assertTrue(html.contains("Publish"), "Publish label missing");
        assertTrue(html.contains("Archive"), "Archive label missing");
        assertTrue(html.contains("action=\"/admin/games/7/delist\""), "Delist form missing");
        assertTrue(html.contains("Delist"), "Delist label missing");
        assertTrue(html.contains("action=\"/admin/games/7/tier-schedule\""), "add tier entry form missing");
        assertTrue(html.contains("action=\"/admin/tier-schedule/31\""), "the future entry can be changed");
        assertTrue(html.contains("action=\"/admin/tier-schedule/31/delete\""), "the future entry can be removed");
        assertFalse(html.contains("action=\"/admin/tier-schedule/30/delete\""),
                "an entry in effect cannot be removed");
        assertLandmarks(html);
    }

    /**
     * Rule (spec.md contract): Publish posts the status and returns to the game page.
     * Sends: POST /admin/games/7/status with status PUBLISHED and an ADMIN token.
     * Expects: a redirect to /admin/games/7?statusChanged; adminChangeStatus("T", 7, "PUBLISHED").
     */
    @Test
    void publish_redirectsBackToTheGame() throws Exception {
        when(authClient.me("T")).thenReturn(ADMIN);

        mockMvc.perform(post("/admin/games/7/status").cookie(token()).param("status", "PUBLISHED"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/games/7?statusChanged"));

        verify(catalogClient).adminChangeStatus("T", 7L, "PUBLISHED");
    }

    // ------------------------------------------------------------------ helpers

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /** @return POST /admin/games with gf_token=T and the example game's form fields */
    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder createPost() {
        return createPost("2027-12-31T00:00");
    }

    /**
     * @param licenseEnd the licenseEnd field as typed
     * @return POST /admin/games with gf_token=T and the example game's form fields
     */
    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder createPost(
            String licenseEnd) {
        return post("/admin/games").cookie(token())
                .param("title", "Frost Harbor")
                .param("slug", "frost-harbor")
                .param("shortDescription", "A quiet puzzle.")
                .param("longDescription", "A quiet puzzle in a frozen port.")
                .param("publisher", "Northwind")
                .param("developer", "Northwind Studio")
                .param("releaseDate", "2026-11-01")
                .param("coverImage", "https://placehold.co/400x225")
                .param("genres", "Puzzle")
                .param("permittedRegions", "US", "EU")
                .param("licenseStart", "2026-01-01T00:00")
                .param("licenseEnd", licenseEnd)
                .param("initialTier", "2");
    }

    /**
     * Sends GET path with gf_token=T as a browser would, expects 200 and returns the HTML.
     */
    private String page(String path) throws Exception {
        return mockMvc.perform(get(path).cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * Builds the exception RestClient throws for a 4xx with the given JSON body. A hand-made
     * exception has no body reader, so one is set (as in ProfilePagesTest.clientError).
     */
    private static HttpClientErrorException clientError(HttpStatus status, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException error = HttpClientErrorException.create(status, status.getReasonPhrase(),
                headers, json.getBytes(UTF_8), UTF_8);
        error.setBodyConvertFunction(type -> JSON.readValue(json, type.toClass()));
        return error;
    }

    /** @return the part of the page from "<header" to "</header>" */
    private static String header(String html) {
        int start = html.indexOf("<header");
        int end = html.indexOf("</header>");
        assertTrue(start >= 0 && end > start, "header landmark missing");
        return html.substring(start, end);
    }

    /** @return the first {@code <input ...>} tag with name="fieldName" */
    private static String inputTag(String html, String fieldName) {
        Matcher matcher = Pattern.compile("<input[^>]*name=\"" + fieldName + "\"[^>]*>").matcher(html);
        assertTrue(matcher.find(), "no input named " + fieldName + ": " + html);
        return matcher.group();
    }

    /** Checks that the input named fieldName has an id and a label for that id. */
    private static void assertLabelled(String html, String fieldName) {
        String input = inputTag(html, fieldName);
        Matcher id = Pattern.compile("\\sid=\"([^\"]+)\"").matcher(input);
        assertTrue(id.find(), "the " + fieldName + " input needs an id: " + input);
        String idValue = id.group(1);
        assertNotNull(idValue);
        assertTrue(Pattern.compile("<label[^>]*for=\"" + Pattern.quote(idValue) + "\"").matcher(html).find(),
                "no label for the " + fieldName + " input");
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the admin pages");
    }
}
