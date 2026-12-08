package com.gameflix.web;

import com.gameflix.web.dto.StartedSession;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The play page's device description and the heartbeat passthrough of run
 * 18-sessions-and-heartbeat (spec.md contract, SubscriptionPageController; AC-4; docs/SPEC-R2.md
 * sections 7.6, 8.4 and 8.5).
 *
 * <p>Plain controller tests: the Subscription client is a Mockito mock, the cookie helper is the
 * real {@link TokenCookie}, and the requests are Spring's mock requests. No server, no network.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class PlayHeartbeatTest {

    // Real User-Agent strings of current browsers.
    static final String CHROME_MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String EDGE_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";
    private static final String FIREFOX_LINUX = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";
    private static final String SAFARI_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1";
    private static final String CHROME_ANDROID = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    // The 503 body of the contract when Subscription is down or unreachable.
    private static final String SERVICE_DOWN_MESSAGE = "GameFlix cannot reach one of its services. Please try again.";

    // Turns JSON text into a Java object, for the hand-made exceptions below.
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // @Mock: a stand-in for the service client that does only what a test tells it to.
    @Mock
    private SubscriptionClient subscriptionClient;

    // The Catalog client the controller asks for the play page's cover (run 36); unstubbed, it answers null.
    @Mock
    private CatalogClient catalogClient;

    // ------------------------------------------------------------------ deviceFrom

    /**
     * Run 18, AC-4. Rule (contract deviceFrom): "{Browser} on {OS}" from a real User-Agent.
     * Sends: deviceFrom with Chrome on a Mac.
     * Expects: "Chrome on macOS".
     */
    @Test
    void deviceFrom_chromeOnMac() {
        assertEquals("Chrome on macOS", SubscriptionPageController.deviceFrom(CHROME_MAC));
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): Edge also says "Chrome" in its User-Agent, so Edge
     * must be recognised first.
     * Sends: deviceFrom with Edge on Windows.
     * Expects: "Edge on Windows".
     */
    @Test
    void deviceFrom_edgeOnWindows() {
        assertEquals("Edge on Windows", SubscriptionPageController.deviceFrom(EDGE_WINDOWS));
    }

    /**
     * Run 18, AC-4. Rule (contract): Firefox on Linux.
     * Sends: deviceFrom with Firefox on Linux.
     * Expects: "Firefox on Linux".
     */
    @Test
    void deviceFrom_firefoxOnLinux() {
        assertEquals("Firefox on Linux", SubscriptionPageController.deviceFrom(FIREFOX_LINUX));
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): an iPhone says "like Mac OS X", so iOS must be
     * recognised before macOS.
     * Sends: deviceFrom with Safari on an iPhone.
     * Expects: "Safari on iOS".
     */
    @Test
    void deviceFrom_safariOnIphone() {
        assertEquals("Safari on iOS", SubscriptionPageController.deviceFrom(SAFARI_IPHONE));
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): Android says "Linux" and "Safari" too, so Android
     * and Chrome must be recognised first.
     * Sends: deviceFrom with Chrome on Android.
     * Expects: "Chrome on Android".
     */
    @Test
    void deviceFrom_chromeOnAndroid() {
        assertEquals("Chrome on Android", SubscriptionPageController.deviceFrom(CHROME_ANDROID));
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): no User-Agent at all.
     * Sends: deviceFrom(null) and deviceFrom("   ").
     * Expects: "Unknown device" for both.
     */
    @Test
    void deviceFrom_nullOrBlank_isUnknownDevice() {
        assertEquals("Unknown device", SubscriptionPageController.deviceFrom(null));
        assertEquals("Unknown device", SubscriptionPageController.deviceFrom("   "));
    }

    /**
     * Run 18. EDGE CASE. Rule (contract: at most 200 characters, the column's size).
     * Sends: deviceFrom with a 5000-character User-Agent, and with each real one above.
     * Expects: every result is at most 200 characters.
     */
    @Test
    void deviceFrom_isNeverLongerThan200() {
        String[] agents = {"Mozilla/5.0 " + "x".repeat(5000), CHROME_MAC, EDGE_WINDOWS, FIREFOX_LINUX,
                SAFARI_IPHONE, CHROME_ANDROID};
        for (String agent : agents) {
            assertTrue(SubscriptionPageController.deviceFrom(agent).length() <= 200, agent);
        }
    }

    // ------------------------------------------------------------------ play

    /**
     * Run 18, AC-4. Rule (SPEC-R2 8.4; contract): Subscription's 409 "Choose a profile first"
     * sends the browser to pick a profile.
     * Sends: POST /play/5 with gf_token=T while startSession throws 409 {"message":"Choose a
     * profile first"}.
     * Expects: "redirect:/profiles".
     */
    @Test
    void play_withoutProfile_redirectsToProfiles() {
        when(subscriptionClient.startSession("T", 5L, "Chrome on macOS"))
                .thenThrow(ProfilePagesTest.conflict("Choose a profile first"));

        String view = controller().play(5L, signedInRequest(CHROME_MAC), new ExtendedModelMap());

        assertEquals("redirect:/profiles", view);
    }

    /**
     * Run 18, AC-4. Rule (contract): the device description sent to Subscription is
     * deviceFrom(User-Agent).
     * Sends: POST /play/5 with gf_token=T and a Chrome-on-macOS User-Agent; the session is granted.
     * Expects: the "play" view; startSession("T", 5, "Chrome on macOS") was called; the model has
     * the session.
     */
    @Test
    void play_sendsDeviceFromUserAgent() {
        StartedSession granted = new StartedSession(11L, 5L, "Ember Wastes Run",
                Instant.parse("2026-12-08T12:00:00Z"), 60);
        when(subscriptionClient.startSession("T", 5L, "Chrome on macOS")).thenReturn(granted);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().play(5L, signedInRequest(CHROME_MAC), model);

        assertEquals("play", view);
        verify(subscriptionClient).startSession("T", 5L, "Chrome on macOS");
        assertEquals(granted, model.get("playSession"));
    }

    // ------------------------------------------------------------------ heartbeat passthrough

    /**
     * Run 18. SECURITY. Rule (contract): no sign-in cookie → 401, Subscription never called.
     * Sends: POST /play/sessions/7/heartbeat with no cookie.
     * Expects: 401; the client is never called.
     */
    @Test
    void heartbeat_withoutCookie_is401() {
        ResponseEntity<String> response = controller().heartbeat(7L, new MockHttpServletRequest());

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        verifyNoInteractions(subscriptionClient);
    }

    /**
     * Run 18, AC-4. Rule (contract): 200 passes Subscription's body through.
     * Sends: POST /play/sessions/7/heartbeat with gf_token=T; the client returns the JSON body.
     * Expects: 200 with exactly that body.
     */
    @Test
    void heartbeat_ok_passesBodyThrough() {
        String body = "{\"sessionId\":7,\"lastSeenAt\":\"2026-12-08T12:00:00Z\"}";
        when(subscriptionClient.heartbeat("T", 7L)).thenReturn(body);

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(body, response.getBody());
    }

    /**
     * Run 18, AC-4. Rule (contract; SPEC-R2 8.5): a 403 denial passes through with its body, so the
     * script can show the message.
     * Sends: heartbeat while the client throws 403 {"reasonCode":"NO_SUBSCRIPTION","message":
     * "Subscribe to play this game."}.
     * Expects: 403 with that body.
     */
    @Test
    void heartbeat_forbidden_passesStatusAndBodyThrough() {
        String body = "{\"reasonCode\":\"NO_SUBSCRIPTION\",\"message\":\"Subscribe to play this game.\"}";
        when(subscriptionClient.heartbeat("T", 7L)).thenThrow(clientError(HttpStatus.FORBIDDEN, body));

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(body, response.getBody());
    }

    /**
     * Run 18, AC-4. Rule (contract): an ended session's 409 passes through with its body.
     * Sends: heartbeat while the client throws 409 {"message":"This session has ended"}.
     * Expects: 409 with that body.
     */
    @Test
    void heartbeat_conflict_passesStatusAndBodyThrough() {
        String body = "{\"message\":\"This session has ended\"}";
        when(subscriptionClient.heartbeat("T", 7L)).thenThrow(clientError(HttpStatus.CONFLICT, body));

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(body, response.getBody());
    }

    /**
     * Run 18, AC-4. Rule (contract): an expired token → 401 {"message":"Please sign in again"}.
     * Sends: heartbeat while the client throws 401.
     * Expects: 401 whose body contains "Please sign in again".
     */
    @Test
    void heartbeat_unauthorized_is401WithSignInMessage() {
        when(subscriptionClient.heartbeat("T", 7L))
                .thenThrow(clientError(HttpStatus.UNAUTHORIZED, "{\"message\":\"Unauthorized\"}"));

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertTrue(response.getBody().contains("Please sign in again"), response.getBody());
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): Subscription's 5xx → 503 with the fixed message.
     * Sends: heartbeat while the client throws HttpServerErrorException 503.
     * Expects: 503 whose body contains "GameFlix cannot reach one of its services. Please try again."
     */
    @Test
    void heartbeat_serverError_is503() {
        HttpServerErrorException down = HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE,
                "Service Unavailable", new HttpHeaders(), "{\"message\":\"down\"}".getBytes(UTF_8), UTF_8);
        when(subscriptionClient.heartbeat("T", 7L)).thenThrow(down);

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertTrue(response.getBody().contains(SERVICE_DOWN_MESSAGE), response.getBody());
    }

    /**
     * Run 18, AC-4. EDGE CASE. Rule (contract): Subscription unreachable → 503 with the fixed message.
     * Sends: heartbeat while the client throws ResourceAccessException.
     * Expects: 503 whose body contains the fixed message.
     */
    @Test
    void heartbeat_unreachable_is503() {
        when(subscriptionClient.heartbeat("T", 7L)).thenThrow(new ResourceAccessException("Connection refused"));

        ResponseEntity<String> response = controller().heartbeat(7L, signedInRequest(CHROME_MAC));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertTrue(response.getBody().contains(SERVICE_DOWN_MESSAGE), response.getBody());
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with the mock clients and a real cookie helper */
    private SubscriptionPageController controller() {
        return new SubscriptionPageController(subscriptionClient, new TokenCookie(), catalogClient);
    }

    /**
     * @param userAgent the browser's User-Agent header
     * @return a request with gf_token=T and that User-Agent
     */
    private static MockHttpServletRequest signedInRequest(String userAgent) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"));
        request.addHeader(HttpHeaders.USER_AGENT, userAgent);
        return request;
    }

    /**
     * Builds the exception RestClient throws for a 4xx with this JSON body, readable both as text
     * and through getResponseBodyAs (a hand-made exception has no body reader, so one is set).
     *
     * @param status the 4xx status
     * @param json   the response body
     * @return the matching HttpClientErrorException subclass
     */
    private static HttpClientErrorException clientError(HttpStatus status, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException error = HttpClientErrorException.create(status, status.getReasonPhrase(),
                headers, json.getBytes(UTF_8), UTF_8);
        error.setBodyConvertFunction(type -> JSON.readValue(json, type.toClass()));
        return error;
    }
}
