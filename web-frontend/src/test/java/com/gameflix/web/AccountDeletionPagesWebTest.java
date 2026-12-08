package com.gameflix.web;

import com.gameflix.web.dto.DeletionResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The account deletion and recovery pages (run 24-account-deletion, spec.md AC-5 and the
 * web-frontend contract; idea.md "Behavior" (pages); docs/SPEC-R2.md section 8.2; REQ-DAT-008 to
 * 010).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link AccountDeletionPageController},
 * the error advice, the profile check, the interceptors and Thymeleaf, with Mockito stand-ins for
 * the three service clients. It sends requests through MockMvc and reads the answer. No server,
 * network or service.
 */
// @WebMvcTest(AccountDeletionPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AccountDeletionPageController.class)
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class AccountDeletionPagesWebTest {

    // Reads the JSON body of a hand-made exception, as RestClient would for a real one.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // A recovery code as Auth makes them, and its end date.
    private static final String CODE = "ABCDE-FGHJK-MNPQR-STUV2";
    private static final Instant RECOVERABLE_UNTIL = Instant.parse("2026-12-22T12:00:00Z");

    // The fixed texts of the spec.md contract.
    private static final String SAVE_SENTENCE =
            "Save this code. It is the only way to restore your account within 14 days.";
    private static final String CANCEL_FIRST = "Cancel your subscription before deleting your account";
    private static final String CODE_NOT_VALID = "That recovery code is not valid";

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
    AccountDeletionPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ GET /account/delete

    /**
     * Rule (spec.md contract: signed in, else redirect:/login).
     * Sends: GET /account/delete with no cookie.
     * Expects: a redirect to /login.
     */
    @Test
    void deleteForm_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(get("/account/delete"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    /**
     * Rule AC-5 (idea.md "Behavior", pages): the delete page is a POST form with labelled password
     * and confirmUsername inputs, never cached, plain HTML.
     * Sends: GET /account/delete with gf_token=T.
     * Expects: 200; a POST form to /account/delete; inputs named password and confirmUsername,
     * each with a label; Cache-Control no-store; header, main, footer; no "<script".
     */
    @Test
    void deleteForm_signedIn_showsLabelledForm() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));

        MockHttpServletResponse response = mockMvc.perform(get("/account/delete").cookie(token())
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        String html = response.getContentAsString();

        assertPostFormTo(html, "/account/delete");
        assertLabelledInput(html, "password");
        assertLabelledInput(html, "confirmUsername");
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertLandmarks(html);
    }

    // ------------------------------------------------------------------ POST /account/delete

    /**
     * Rule AC-5 (idea.md "Behavior", pages: the code shown once with the sentence): success shows
     * the code and the sentence, clears the sign-in cookie, and the page is never cached.
     * Sends: POST /account/delete with gf_token=T, password, confirmUsername; requestDeletion
     * returns the code, recoverable until 2026-12-22T12:00:00Z.
     * Expects: 200; the code; the date 2026-12-22 (or Dec 22, 2026); SAVE_SENTENCE; a Set-Cookie
     * for gf_token with Max-Age=0; Cache-Control no-store; no "<script".
     */
    @Test
    void delete_success_showsCodeOnceAndSignsOut() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestDeletion("T", "correct-horse-battery-1", "debra_s"))
                .thenReturn(new DeletionResult(CODE, RECOVERABLE_UNTIL));

        MockHttpServletResponse response = mockMvc.perform(deleteForm())
                .andExpect(status().isOk())
                .andReturn().getResponse();
        String html = response.getContentAsString();

        assertTrue(html.contains(CODE), "the recovery code missing: " + html);
        assertTrue(html.contains("2026-12-22") || html.contains("Dec 22, 2026"), "the end date missing: " + html);
        assertTrue(html.contains(SAVE_SENTENCE), "the sentence missing: " + html);
        assertTrue(clearsAccessCookie(response), "gf_token is not cleared: " + response.getHeaders("Set-Cookie"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertLandmarks(html);
    }

    /**
     * Rule AC-5 (spec.md contract: on 400 the form again with the service's message).
     * Sends: POST /account/delete; requestDeletion throws 400 {"message":"Password is incorrect"}.
     * Expects: the form again (password input) with "Password is incorrect"; no code shown.
     */
    @Test
    void delete_wrongPassword_showsFormWithMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestDeletion(anyString(), anyString(), anyString()))
                .thenThrow(clientError(HttpStatus.BAD_REQUEST, "{\"message\":\"Password is incorrect\"}"));

        String html = mockMvc.perform(deleteForm())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("Password is incorrect"), "the message missing: " + html);
        assertLabelledInput(html, "password");
        assertFalse(html.contains(SAVE_SENTENCE), "no code page after a refusal");
    }

    /**
     * Rule AC-5 (spec.md contract: on 409 the form again with the service's message).
     * Sends: POST /account/delete; requestDeletion throws 409 {"message": CANCEL_FIRST}.
     * Expects: the page contains CANCEL_FIRST; no code shown.
     */
    @Test
    void delete_activeSubscription_showsCancelFirstMessage() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestDeletion(anyString(), anyString(), anyString()))
                .thenThrow(clientError(HttpStatus.CONFLICT, "{\"message\":\"" + CANCEL_FIRST + "\"}"));

        String html = mockMvc.perform(deleteForm())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains(CANCEL_FIRST), "the 409 message missing: " + html);
        assertFalse(html.contains(SAVE_SENTENCE), "no code page after a refusal");
    }

    // ------------------------------------------------------------------ /account/recover

    /**
     * Rule AC-5 (idea.md "Behavior", pages: /account/recover): a public page with labelled
     * username and recoveryCode inputs in a POST form, never cached.
     * Sends: GET /account/recover with no cookie.
     * Expects: 200; a POST form to /account/recover; labelled username and recoveryCode inputs;
     * Cache-Control no-store; header, main, footer; no "<script".
     */
    @Test
    void recoverForm_isPublicWithLabelledInputs() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/account/recover").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        String html = response.getContentAsString();

        assertPostFormTo(html, "/account/recover");
        assertLabelledInput(html, "username");
        assertLabelledInput(html, "recoveryCode");
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertLandmarks(html);
    }

    /**
     * Rule AC-5 (spec.md contract: POST /account/recover → redirect:/login?recovered).
     * Sends: POST /account/recover username=debra_s, recoveryCode=CODE; recoverAccount succeeds.
     * Expects: a redirect to /login?recovered; recoverAccount("debra_s", CODE) called.
     */
    @Test
    void recover_success_redirectsToLogin() throws Exception {
        mockMvc.perform(post("/account/recover").param("username", "debra_s").param("recoveryCode", CODE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?recovered"));

        verify(authClient).recoverAccount("debra_s", CODE);
    }

    /**
     * Rule AC-5 (spec.md contract: on 400 the form again with "That recovery code is not valid").
     * Sends: POST /account/recover; recoverAccount throws 400 {"message": CODE_NOT_VALID}.
     * Expects: the form again with CODE_NOT_VALID.
     */
    @Test
    void recover_wrongCode_showsFormWithMessage() throws Exception {
        doThrow(clientError(HttpStatus.BAD_REQUEST, "{\"message\":\"" + CODE_NOT_VALID + "\"}"))
                .when(authClient).recoverAccount(anyString(), anyString());

        String html = mockMvc.perform(post("/account/recover").param("username", "debra_s")
                        .param("recoveryCode", "AAAAA-BBBBB-CCCCC-DDDDD").accept(MediaType.TEXT_HTML))
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains(CODE_NOT_VALID), "the message missing: " + html);
        assertLabelledInput(html, "recoveryCode");
    }

    /**
     * Rule (spec.md contract: signed in, else redirect:/login): a deletion cannot be sent without
     * a sign-in.
     * Sends: POST /account/delete with no cookie.
     * Expects: a redirect to /login; Auth is never asked.
     */
    @Test
    void delete_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(post("/account/delete").param("password", "x").param("confirmUsername", "debra_s"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        verify(authClient, never()).requestDeletion(anyString(), anyString(), anyString());
    }

    // ------------------------------------------------------------------ helpers

    /** @return the signed-in POST of the delete form with debra_s's password and username */
    private static MockHttpServletRequestBuilder deleteForm() {
        return post("/account/delete").cookie(token())
                .param("password", "correct-horse-battery-1")
                .param("confirmUsername", "debra_s")
                .accept(MediaType.TEXT_HTML);
    }

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /**
     * @param response the answer
     * @return true if one Set-Cookie header deletes gf_token (Max-Age=0)
     */
    private static boolean clearsAccessCookie(MockHttpServletResponse response) {
        List<String> setCookies = response.getHeaders("Set-Cookie");
        for (String setCookie : setCookies) {
            if (setCookie.startsWith("gf_token=") && setCookie.contains("Max-Age=0")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks that the page has a form posting to the given action.
     *
     * @param html   the page
     * @param action the form's action
     */
    private static void assertPostFormTo(String html, String action) {
        int form = html.indexOf("action=\"" + action + "\"");
        assertTrue(form >= 0, "form to " + action + " missing: " + html);
        String formTag = html.substring(html.lastIndexOf("<form", form), html.indexOf(">", form) + 1);
        assertTrue(formTag.toLowerCase().contains("method=\"post\""), "the form must be a POST: " + formTag);
    }

    /**
     * Checks that an input with this name exists and that a label points at its id.
     *
     * @param html the page
     * @param name the input's name (and id)
     */
    private static void assertLabelledInput(String html, String name) {
        assertTrue(html.contains("name=\"" + name + "\""), "input " + name + " missing: " + html);
        assertTrue(html.contains("id=\"" + name + "\""), "input " + name + " has no id");
        assertTrue(html.contains("for=\"" + name + "\""), "input " + name + " has no label");
    }

    /**
     * Builds the exception RestClient throws for a 4xx with the given JSON body. A hand-made
     * exception has no body reader, so one is set (as in DataExportPagesWebTest.clientError).
     */
    private static HttpClientErrorException clientError(HttpStatus status, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException error = HttpClientErrorException.create(status, status.getReasonPhrase(),
                headers, json.getBytes(UTF_8), UTF_8);
        error.setBodyConvertFunction(type -> JSON.readValue(json, type.toClass()));
        return error;
    }

    /** Checks the header, main and footer landmarks and the absence of JavaScript. */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
        assertFalse(html.contains("<script"), "no JavaScript on the deletion pages");
    }
}
