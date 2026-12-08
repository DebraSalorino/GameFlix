package com.gameflix.web;

import com.gameflix.web.dto.ExportLink;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpServerErrorException;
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
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The data export pages: requesting an export from the account page and downloading it through
 * the web tier (run 23-data-export, spec.md AC-5 and the web-frontend contract; idea.md
 * "Behavior" (page); docs/SPEC-R2.md section 8.2; REQ-DAT-001 to 003).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link DataExportPageController}, the
 * error advice, the profile check, the interceptors and Thymeleaf, with Mockito stand-ins for the
 * three service clients. It sends requests through MockMvc and reads the answer. No server,
 * network or service.
 */
// @WebMvcTest(DataExportPageController.class): start only the web layer, with this one controller.
@WebMvcTest(DataExportPageController.class)
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class DataExportPagesWebTest {

    // Reads the JSON body of a hand-made exception, as RestClient would for a real one.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // A download token as Auth makes them: 43 Base64URL characters.
    private static final String DOWNLOAD_TOKEN = "k3J9xQ2mVb7Lw0Zp5sTn8YrA1cEoUi4gHdF6jM_-qWe";

    // When the example link expires.
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-15T12:00:00Z");

    // The fixed refusal of an expired, used or unknown link (spec.md contract).
    private static final String GONE_MESSAGE = "This download link has expired or was already used";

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
    DataExportPagesWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    // ------------------------------------------------------------------ POST /account/export

    /**
     * Rule (spec.md contract: signed in, else redirect:/login): only a signed-in visitor can ask
     * for an export.
     * Sends: POST /account/export with no cookie.
     * Expects: a redirect to /login; Auth is never asked for an export.
     */
    @Test
    void requestExport_withoutCookie_redirectsToLogin() throws Exception {
        mockMvc.perform(post("/account/export"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        verify(authClient, never()).requestExport(anyString());
    }

    /**
     * Rule AC-5 (idea.md "Behavior", page): the page shows the link once, with its expiry date and
     * "This link works once.", as plain HTML.
     * Sends: POST /account/export with gf_token=T; requestExport("T") returns export 7 with the
     * example token, expiring 2026-12-15T12:00:00Z.
     * Expects: 200; href="/exports/<token>"; the date 2026-12-15 (or Dec 15, 2026); "This link
     * works once."; header, main, footer; no "<script".
     */
    @Test
    void requestExport_signedIn_showsTheLinkOnce() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestExport("T")).thenReturn(new ExportLink(7L, DOWNLOAD_TOKEN, EXPIRES_AT));

        String html = mockMvc.perform(post("/account/export").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("href=\"/exports/" + DOWNLOAD_TOKEN + "\""), "download link missing: " + html);
        assertTrue(html.contains("2026-12-15") || html.contains("Dec 15, 2026"), "expiry date missing: " + html);
        assertTrue(html.contains("This link works once."), "\"This link works once.\" missing");
        assertLandmarks(html);
        verify(authClient).requestExport("T");
    }

    // ------------------------------------------------------------------ GET /exports/{token}

    /**
     * Rule AC-5 (spec.md contract: no sign-in needed): the download passes Auth's bytes through
     * as a JSON attachment named gameflix-export.json.
     * Sends: GET /exports/<token> with no cookie; downloadExport(token) returns {"account":{}}.
     * Expects: 200; Content-Type application/json; Content-Disposition with "attachment" and
     * filename "gameflix-export.json"; the body is exactly those bytes.
     */
    @Test
    void download_withoutCookie_returnsTheFile() throws Exception {
        byte[] file = "{\"account\":{}}".getBytes(UTF_8);
        when(authClient.downloadExport(DOWNLOAD_TOKEN)).thenReturn(file);

        MockHttpServletResponse response = mockMvc.perform(get("/exports/" + DOWNLOAD_TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertNotNull(response.getContentType(), "Content-Type missing");
        assertTrue(response.getContentType().startsWith("application/json"), "Content-Type: " + response.getContentType());
        String disposition = response.getHeader("Content-Disposition");
        assertNotNull(disposition, "Content-Disposition missing");
        assertTrue(disposition.contains("attachment"), "not an attachment: " + disposition);
        assertTrue(disposition.contains("gameflix-export.json"), "file name missing: " + disposition);
        assertArrayEquals(file, response.getContentAsByteArray());
    }

    /**
     * Rule AC-4 shown on the page (spec.md contract: on 410 → export-gone with status 410): a used
     * or expired link shows the message, with status 410.
     * Sends: GET /exports/<token> with no cookie; downloadExport throws 410
     * {"message": GONE_MESSAGE}.
     * Expects: 410; the page contains GONE_MESSAGE; header, main, footer; no "<script".
     */
    @Test
    void download_gone_shows410Page() throws Exception {
        when(authClient.downloadExport(DOWNLOAD_TOKEN))
                .thenThrow(clientError(HttpStatus.GONE, "{\"message\":\"" + GONE_MESSAGE + "\"}"));

        String html = mockMvc.perform(get("/exports/" + DOWNLOAD_TOKEN).accept(MediaType.TEXT_HTML))
                .andExpect(status().isGone())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains(GONE_MESSAGE), "the 410 message: " + html);
        assertLandmarks(html);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Rule (run 23 review): neither the page with the one-time link nor the downloaded file may be
     * kept by a browser or proxy cache.
     * Sends: POST /account/export (signed in), then GET /exports/{token}.
     * Expects: Cache-Control "no-store" on both; X-Content-Type-Options "nosniff" on the file.
     */
    @Test
    void exportPages_areNeverCached() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestExport("T")).thenReturn(new ExportLink(7L, DOWNLOAD_TOKEN, EXPIRES_AT));
        when(authClient.downloadExport(DOWNLOAD_TOKEN)).thenReturn("{}".getBytes(StandardCharsets.UTF_8));

        MockHttpServletResponse linkPage = mockMvc.perform(post("/account/export").cookie(token())
                        .accept(MediaType.TEXT_HTML))
                .andReturn().getResponse();
        MockHttpServletResponse file = mockMvc.perform(get("/exports/" + DOWNLOAD_TOKEN)).andReturn().getResponse();

        assertEquals("no-store", linkPage.getHeader("Cache-Control"));
        assertEquals("no-store", file.getHeader("Cache-Control"));
        assertEquals("nosniff", file.getHeader("X-Content-Type-Options"));
    }

    /**
     * Rule (SPEC-R2 4.6: 503 if a service cannot be reached; run 23 review): when Auth answers 503
     * the user sees the "try again later" page, not a link.
     * Sends: POST /account/export (signed in); requestExport throws 503.
     * Expects: status 503; no "/exports/" link on the page.
     */
    @Test
    void requestExport_serviceDown_showsTheDownPage() throws Exception {
        when(authClient.me("T")).thenReturn(ProfilePagesTest.user(null, 1));
        when(authClient.requestExport("T")).thenThrow(
                HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "down", null, null, null));

        String html = mockMvc.perform(post("/account/export").cookie(token()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString();

        assertFalse(html.contains("/exports/"), "no link on the error page");
    }

    /** @return the access cookie gf_token=T */
    private static Cookie token() {
        return new Cookie("gf_token", "T");
    }

    /**
     * Builds the exception RestClient throws for a 4xx with the given JSON body (for 410 that is
     * HttpClientErrorException.Gone). A hand-made exception has no body reader, so one is set
     * (as in AdminAccountPagesWebTest.clientError).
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
        assertFalse(html.contains("<script"), "no JavaScript on the export pages");
    }
}
