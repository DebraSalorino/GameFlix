package com.gameflix.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Login and registration limits through the real web layer (run 08-rate-limiting, spec.md AC-2,
 * AC-3, AC-4; idea.md "Done when" 3, 4, 5; docs/SPEC-R2.md section 5; REQ-SEC-007 to 009).
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts the account page controller, the
 * refresh and rate-limit interceptors and their registration, the error handler, Thymeleaf, and a
 * clock fixed at 2026-12-07T12:00:00Z, with Mockito stand-ins for the three service clients. It
 * sends form POSTs through MockMvc from the address 192.0.2.10. No server, network or service.
 *
 * <p>The limiter keeps its counts in memory for the life of the Spring context, so each test gets
 * a fresh context (see {@code @DirtiesContext}) and starts from zero.
 */
// @WebMvcTest(AccountPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AccountPageController.class)
// @Import: also create these beans in the slice (cookie helper, both interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the fixed clock;
// run 10: the profile check the error advice needs).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class, RateLimitWebTest.FixedClock.class})
// @TestPropertySource: the SRS limits (15, 30, 3), stated here so the test does not depend on
// the defaults in application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
// @DirtiesContext(AFTER_EACH_TEST_METHOD): throw the context (and the limiter's counts) away
// after each test, so one test's attempts never count against another's.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RateLimitWebTest {

    /** The source address every request in this class comes from (a documentation address). */
    private static final String ADDRESS = "192.0.2.10";

    /**
     * Supplies a clock that never moves, so no attempt leaves its window during a test.
     *
     * <p>Where it sits: injected into {@link RateLimiter} in place of the application's
     * {@code Clock.systemUTC()}.
     */
    // @TestConfiguration: extra beans for tests only.
    @TestConfiguration
    static class FixedClock {

        /**
         * A distinct bean name and @Primary, so this clock wins over the application's own
         * {@code clock} bean without overriding it.
         *
         * @return a clock fixed at 2026-12-07T12:00:00Z
         */
        // @Primary: when two Clock beans exist, inject this one.
        @Bean
        @Primary
        Clock fixedTestClock() {
            return Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    // @MockitoBean: puts a Mockito stand-in into the Spring context in place of the real client.
    @MockitoBean
    private AuthClient authClient;

    @MockitoBean
    private CatalogClient catalogClient;

    @MockitoBean
    private SubscriptionClient subscriptionClient;

    private final MockMvc mockMvc;

    /**
     * Receives the slice's MockMvc, which sends fake requests through the interceptors and controller.
     *
     * @param mockMvc the fake HTTP client
     */
    // @Autowired: in a test class, Spring needs this to know it should fill the constructor parameters.
    @Autowired
    RateLimitWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-2 and AC-4: three registrations per address per hour; the 4th is refused with 429,
     * a page that keeps the landmarks and states the minutes left, and Auth is not called.
     * Sends: 4 POST /register (username, email, password, region) from 192.0.2.10; Auth's
     * register succeeds.
     * Expects: the first 3 redirect; the 4th is 429 with "Too many attempts. Try again in 60
     * minutes." and the header, main and footer landmarks; authClient.register called 3 times.
     */
    @Test
    void fourthRegistrationFromOneAddress_is429_andAuthIsNotCalled() throws Exception {
        for (int attempt = 1; attempt <= 3; attempt++) {
            mockMvc.perform(registerPost("player" + attempt))
                    .andExpect(status().is3xxRedirection());
        }

        MvcResult refused = mockMvc.perform(registerPost("player4"))
                .andExpect(status().isTooManyRequests())
                .andReturn();

        String html = refused.getResponse().getContentAsString();
        assertTrue(html.contains("Too many attempts. Try again in 60 minutes."), "minutes left in text: " + html);
        assertLandmarks(html);
        verify(authClient, times(3)).register(anyString(), anyString(), anyString(), anyString(), anyBoolean());
    }

    /**
     * Rule AC-3 and AC-4: fifteen logins per email per 15 minutes; the email key ignores letter
     * case; the 16th is refused with 429 and Auth is not called.
     * Sends: 15 POST /login email=debra@example.test (Auth answers 401 each time), then a 16th
     * with email=Debra@Example.test, all from 192.0.2.10.
     * Expects: the first 15 render the login page (200); the 16th is 429 with "Too many
     * attempts. Try again in 15 minutes." and the landmarks; authClient.login called 15 times.
     */
    @Test
    void sixteenthLoginForOneEmail_is429_ignoringCase() throws Exception {
        when(authClient.login(anyString(), anyString())).thenThrow(wrongPassword());

        for (int attempt = 1; attempt <= 15; attempt++) {
            mockMvc.perform(loginPost("debra@example.test"))
                    .andExpect(status().isOk());
        }

        MvcResult refused = mockMvc.perform(loginPost("Debra@Example.test"))
                .andExpect(status().isTooManyRequests())
                .andReturn();

        String html = refused.getResponse().getContentAsString();
        assertTrue(html.contains("Too many attempts. Try again in 15 minutes."), "minutes left in text: " + html);
        assertLandmarks(html);
        verify(authClient, times(15)).login(anyString(), anyString());
    }

    /**
     * Rule AC-3: thirty logins per source address per 15 minutes, whatever the email.
     * Sends: 30 POST /login from 192.0.2.10, each with a different email (Auth answers 401),
     * then a 31st with yet another email.
     * Expects: the first 30 are 200; the 31st is 429; authClient.login called 30 times.
     */
    @Test
    void thirtyFirstLoginFromOneAddress_is429() throws Exception {
        when(authClient.login(anyString(), anyString())).thenThrow(wrongPassword());

        for (int attempt = 1; attempt <= 30; attempt++) {
            mockMvc.perform(loginPost("user" + attempt + "@example.test"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(loginPost("user31@example.test"))
                .andExpect(status().isTooManyRequests());
        verify(authClient, times(30)).login(anyString(), anyString());
    }

    /**
     * Rule (contract): only POSTs are limited; showing the sign-in form never is.
     * Sends: 40 GET /login from 192.0.2.10.
     * Expects: every one is 200.
     */
    @Test
    void getLogin_isNeverLimited() throws Exception {
        for (int attempt = 1; attempt <= 40; attempt++) {
            mockMvc.perform(get("/login")
                            .with(fromAddress())
                            .accept(MediaType.TEXT_HTML))
                    .andExpect(status().isOk());
        }
    }

    /**
     * Run 08 review (blocker). Rule: a path parameter cannot dodge the limit; "/login;x=1" is
     * routed to the sign-in form, so it is counted as "/login".
     * Sends: 15 POST /login;jsessionid=abc for debra@example.test (Auth answers 401), then a 16th
     * to plain /login.
     * Expects: the 16th is 429; authClient.login called 15 times.
     */
    @Test
    void pathParameter_isCountedLikeThePlainPath() throws Exception {
        when(authClient.login(anyString(), anyString())).thenThrow(wrongPassword());

        for (int attempt = 1; attempt <= 15; attempt++) {
            mockMvc.perform(post("/login;jsessionid=abc").with(fromAddress()).accept(MediaType.TEXT_HTML)
                            .param("email", "debra@example.test").param("password", "wrong-password-123"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(loginPost("debra@example.test"))
                .andExpect(status().isTooManyRequests());
        verify(authClient, times(15)).login(anyString(), anyString());
    }

    /**
     * Run 08 review. Rule (D-88): an attempt refused by the address limit is counted nowhere, so it
     * does not use up the account's own limit.
     * Sends: 30 logins with different emails from 192.0.2.10 (address limit reached); 10 more for
     * victim@example.test from that address (all 429); then 15 for victim@example.test from
     * another address, 198.51.100.7.
     * Expects: the 15 from the other address all reach Auth (200).
     */
    @Test
    void refusedByAddress_doesNotCountAgainstTheAccount() throws Exception {
        when(authClient.login(anyString(), anyString())).thenThrow(wrongPassword());
        for (int attempt = 1; attempt <= 30; attempt++) {
            mockMvc.perform(loginPost("user" + attempt + "@example.test")).andExpect(status().isOk());
        }
        for (int attempt = 1; attempt <= 10; attempt++) {
            mockMvc.perform(loginPost("victim@example.test")).andExpect(status().isTooManyRequests());
        }

        for (int attempt = 1; attempt <= 15; attempt++) {
            mockMvc.perform(post("/login")
                            .with(request -> {
                                request.setRemoteAddr("198.51.100.7");
                                return request;
                            })
                            .accept(MediaType.TEXT_HTML)
                            .param("email", "victim@example.test").param("password", "wrong-password-123"))
                    .andExpect(status().isOk());
        }
    }

    /** @return a registration form POST for the given username, from 192.0.2.10 */
    private static MockHttpServletRequestBuilder registerPost(String username) {
        return post("/register")
                .with(fromAddress())
                .accept(MediaType.TEXT_HTML)
                .param("username", username)
                .param("email", username + "@example.test")
                .param("password", "correct-horse-battery")
                .param("region", "US");
    }

    /** @return a login form POST for the given email with a wrong password, from 192.0.2.10 */
    private static MockHttpServletRequestBuilder loginPost(String email) {
        return post("/login")
                .with(fromAddress())
                .accept(MediaType.TEXT_HTML)
                .param("email", email)
                .param("password", "wrong-password-123");
    }

    /** @return a step that sets the request's source address to 192.0.2.10 */
    private static RequestPostProcessor fromAddress() {
        return (MockHttpServletRequest request) -> {
            request.setRemoteAddr(ADDRESS);
            return request;
        };
    }

    /**
     * Builds the 401 RestClient throws for a wrong password. The body converter returns null, so
     * the controller falls back to its generic message.
     *
     * @return a HttpClientErrorException.Unauthorized
     */
    private static HttpClientErrorException wrongPassword() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException unauthorized = HttpClientErrorException.create(HttpStatus.UNAUTHORIZED,
                "Unauthorized", headers, "{\"message\":\"Invalid email or password\"}".getBytes(UTF_8), UTF_8);
        unauthorized.setBodyConvertFunction(type -> null);
        return unauthorized;
    }

    /** Checks the page keeps the header, main and footer landmarks (AC-4). */
    private static void assertLandmarks(String html) {
        assertTrue(html.contains("<header"), "header landmark missing");
        assertTrue(html.contains("<main"), "main landmark missing");
        assertTrue(html.contains("<footer"), "footer landmark missing");
    }
}
