package com.gameflix.web;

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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The sign-in page's error element for screen readers (run 26-accessibility-gate, spec.md AC-6
 * and the login.html contract; docs/SPEC-R2.md section 9.2; REQ-USA-001, 007).
 *
 * <p>Both sign-in fields say {@code aria-describedby="login-error"}. If the element with that id is
 * only rendered when there is an error, the reference points at nothing on a fresh page, which the
 * axe scanner reports on /login. These tests prove the element is always there: empty on a fresh
 * page, holding the generic message after a wrong password.
 *
 * <p>Where it sits: a Spring MVC "slice" test. It starts {@link AccountPageController}, the
 * interceptors, the error advice, the profile check and Thymeleaf, with Mockito stand-ins for the
 * three service clients. It sends requests through MockMvc and reads the HTML. No server, network
 * or service.
 */
// @WebMvcTest(AccountPageController.class): start only the web layer, with this one controller.
@WebMvcTest(AccountPageController.class)
// @Import: also create these beans in the slice (cookie helper, the three interceptors, the limiter,
// the configuration that registers the interceptors, the error advice and the profile check).
@Import({TokenCookie.class, RefreshInterceptor.class, RateLimitInterceptor.class, RateLimiter.class,
        AdminInterceptor.class, WebConfig.class, ServiceErrorHandler.class, ProfileCheck.class})
// @TestPropertySource: the limiter's settings, so the test does not depend on application.properties.
@TestPropertySource(properties = {
        "gameflix.rate-limit.login-per-account=15",
        "gameflix.rate-limit.login-per-ip=30",
        "gameflix.rate-limit.register-per-ip=3"})
class LoginPageWebTest {

    // Any element whose id is login-error, with what it holds between its tags.
    private static final Pattern LOGIN_ERROR =
            Pattern.compile("<(\\w+)[^>]*\\bid=\"login-error\"[^>]*>(.*?)</\\1>", Pattern.DOTALL);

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
    LoginPageWebTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    /**
     * Rule AC-6 (spec.md login.html contract): the id the fields point at always exists.
     * Sends: GET /login with no error and no cookie.
     * Expects: 200; the fields keep aria-describedby="login-error"; an element with id login-error
     * is rendered, and it is empty.
     */
    @Test
    void loginForm_withoutError_rendersEmptyLoginErrorElement() throws Exception {
        String html = mockMvc.perform(get("/login").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);

        assertTrue(html.contains("aria-describedby=\"login-error\""), "fields lost aria-describedby: " + html);
        Matcher element = LOGIN_ERROR.matcher(html);
        assertTrue(element.find(), "no element with id login-error on GET /login: " + html);
        assertEquals("", element.group(2).trim(), "login-error should be empty without an error");
    }

    /**
     * Rule (unchanged behaviour, docs/SPEC.md section 8, M-01): after a wrong password the same
     * element holds the generic message.
     * Sends: POST /login with debra@example.test and a wrong password; Auth answers 401.
     * Expects: 200; the element with id login-error holds "Invalid email or password".
     */
    @Test
    void loginForm_afterWrongPassword_showsMessageInLoginErrorElement() throws Exception {
        when(authClient.login(anyString(), anyString())).thenThrow(wrongPassword());

        String html = mockMvc.perform(post("/login").accept(MediaType.TEXT_HTML)
                        .param("email", "debra@example.test").param("password", "wrong-password-123"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(UTF_8);

        Matcher element = LOGIN_ERROR.matcher(html);
        assertTrue(element.find(), "no element with id login-error after a wrong password: " + html);
        assertEquals("Invalid email or password", element.group(2).trim());
    }

    /**
     * Builds the 401 Auth sends for a wrong password, with its generic JSON message.
     *
     * @return the exception RestClient would throw
     */
    private static HttpClientErrorException wrongPassword() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        HttpClientErrorException unauthorized = HttpClientErrorException.create(HttpStatus.UNAUTHORIZED,
                "Unauthorized", headers, "{\"message\":\"Invalid email or password\"}".getBytes(UTF_8), UTF_8);
        // The body is not read in this slice; the controller falls back to the same generic text.
        unauthorized.setBodyConvertFunction(type -> null);
        return unauthorized;
    }
}
