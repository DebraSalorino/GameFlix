package com.gameflix.web;

import static org.mockito.Mockito.verifyNoInteractions;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * The account pages for run 07-password-and-consent (spec.md AC-6; docs/SPEC-R2.md section 8.2):
 * the register form's marketing-consent checkbox, the Security section's change-password form
 * and the Privacy section's consent switch.
 *
 * <p>Where it sits: the browser posts these forms to {@link AccountPageController}, which calls
 * the Auth Service through {@link AuthClient}. Here the controller methods are called directly
 * with a mocked AuthClient and a real {@link TokenCookie}, so the Set-Cookie headers are the ones
 * a browser would get. No server.
 */
// @ExtendWith(MockitoExtension.class): creates the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class AccountSettingsPagesTest {

    private static final String USERNAME = "debra_s";
    private static final String EMAIL = "debra@example.test";
    private static final String PASSWORD = "correct-horse-battery";
    private static final String REGION = "US";

    private static final String OLD_PASSWORD = "old-pass-123456";
    private static final String NEW_PASSWORD = "new-pass-123456";

    // @Mock: a stand-in for the Auth Service client that does only what a test tells it to.
    @Mock
    private AuthClient authClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    /**
     * Rule AC-6: an unticked checkbox is not sent by the browser, so the form value defaults to
     * false and the Auth Service is told "no consent".
     * Sends: register(username, email, password, "US", false, model), as Spring calls it when the
     * box is not ticked (@RequestParam defaultValue "false").
     * Expects: authClient.register(username, email, password, "US", false); redirect to
     * /login?registered.
     */
    @Test
    void register_withoutCheckbox_sendsConsentFalse() {
        AccountPageController controller = controller();

        String view = controller.register(USERNAME, EMAIL, PASSWORD, REGION, false, new ExtendedModelMap());

        assertEquals("redirect:/login?registered", view);
        verify(authClient).register(USERNAME, EMAIL, PASSWORD, REGION, false);
    }

    /**
     * Rule AC-6: a ticked checkbox sends consent true.
     * Sends: register(username, email, password, "US", true, model).
     * Expects: authClient.register(username, email, password, "US", true); redirect to
     * /login?registered.
     */
    @Test
    void register_withCheckbox_sendsConsentTrue() {
        AccountPageController controller = controller();

        String view = controller.register(USERNAME, EMAIL, PASSWORD, REGION, true, new ExtendedModelMap());

        assertEquals("redirect:/login?registered", view);
        verify(authClient).register(USERNAME, EMAIL, PASSWORD, REGION, true);
    }

    /**
     * Rule AC-6: after a successful password change every sign-in has ended on the Auth Service,
     * so the browser's two cookies are cleared and the user signs in again.
     * Sends: POST /account/password (old-pass-123456 → new-pass-123456) with cookie gf_token=T.
     * Expects: authClient.changePassword("T", old, new); Set-Cookie deletes gf_token and
     * gf_refresh (Max-Age=0); redirect to /login?passwordChanged.
     */
    @Test
    void changePassword_success_clearsBothCookies_andRedirectsToLogin() {
        AccountPageController controller = controller();
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.changePassword(OLD_PASSWORD, NEW_PASSWORD, signedInRequest(), response);

        assertEquals("redirect:/login?passwordChanged", view);
        verify(authClient).changePassword("T", OLD_PASSWORD, NEW_PASSWORD);
        // SECURITY: both tokens are removed from the browser.
        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertTrue(hasDeletedCookie(cookies, "gf_token"), "gf_token must be deleted: " + cookies);
        assertTrue(hasDeletedCookie(cookies, "gf_refresh"), "gf_refresh must be deleted: " + cookies);
    }

    /**
     * Rule (contract): a wrong current password sends the user back to the account page with
     * the "current" error, and the cookies stay (the user is still signed in).
     * Sends: POST /account/password with gf_token=T while Auth answers 400
     * {"message":"Current password is incorrect"}.
     * Expects: redirect to /account?passwordError=current; no Set-Cookie header.
     */
    @Test
    void changePassword_wrongCurrent_redirectsWithCurrentError() {
        AccountPageController controller = controller();
        doThrow(badRequest("{\"message\":\"Current password is incorrect\"}"))
                .when(authClient).changePassword("T", OLD_PASSWORD, NEW_PASSWORD);
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.changePassword(OLD_PASSWORD, NEW_PASSWORD, signedInRequest(), response);

        assertEquals("redirect:/account?passwordError=current", view);
        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).isEmpty());
    }

    /**
     * Rule (contract): any other 400 (for example a new password that is too short) is the
     * "invalid" error.
     * Sends: POST /account/password with gf_token=T while Auth answers 400
     * {"message":"Invalid input","errors":{"newPassword":"size must be between 12 and 64"}}.
     * Expects: redirect to /account?passwordError=invalid.
     */
    @Test
    void changePassword_otherBadRequest_redirectsWithInvalidError() {
        AccountPageController controller = controller();
        doThrow(badRequest("{\"message\":\"Invalid input\",\"errors\":{\"newPassword\":\"size must be between 12 and 64\"}}"))
                .when(authClient).changePassword("T", OLD_PASSWORD, "short");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String view = controller.changePassword(OLD_PASSWORD, "short", signedInRequest(), response);

        assertEquals("redirect:/account?passwordError=invalid", view);
    }

    /**
     * Rule (contract, SPEC-R2 section 4.5): the Privacy switch sends the chosen consent state.
     * Sends: POST /account/marketing-consent with granted=true and gf_token=T.
     * Expects: authClient.setMarketingConsent("T", true); redirect to /account?consentSaved.
     */
    @Test
    void marketingConsent_post_sendsChoice_andRedirects() {
        AccountPageController controller = controller();

        String view = controller.setMarketingConsent(true, signedInRequest());

        assertEquals("redirect:/account?consentSaved", view);
        verify(authClient).setMarketingConsent("T", true);
    }

    // ------------------------------------------------------------------ helpers

    /** @return the controller with this test's mocks and a real TokenCookie */
    private AccountPageController controller() {
        return new AccountPageController(authClient, subscriptionClient, new TokenCookie());
    }

    /** @return a browser request carrying the access cookie gf_token=T and refresh cookie gf_refresh=R */
    private static MockHttpServletRequest signedInRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("gf_token", "T"), new Cookie("gf_refresh", "R"));
        return request;
    }

    /**
     * Builds the exception RestClient throws for a 400 with the given JSON body.
     *
     * @param json the response body
     * @return a HttpClientErrorException.BadRequest
     */
    private static HttpClientErrorException badRequest(String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
        return HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", headers,
                json.getBytes(UTF_8), UTF_8);
    }

    /**
     * Whether the Set-Cookie headers delete the named cookie (empty value and Max-Age=0).
     *
     * @param cookies the Set-Cookie header values
     * @param name    the cookie name
     * @return true if one header deletes it
     */
    private static boolean hasDeletedCookie(List<String> cookies, String name) {
        for (String cookie : cookies) {
            if (cookie.startsWith(name + "=;") && cookie.contains("Max-Age=0")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Run 07 review. Rule: without the sign-in cookie, the two account POSTs ask the user to sign in
     * and call no service.
     * Sends: POST /account/password and POST /account/marketing-consent with no cookies.
     * Expects: "redirect:/login" for both; AuthClient never called.
     */
    @Test
    void accountPosts_withoutCookie_redirectToLogin() {
        AccountPageController controller = new AccountPageController(authClient, subscriptionClient, new TokenCookie());

        assertEquals("redirect:/login", controller.changePassword("a-current-pass", "a-new-password-1",
                new MockHttpServletRequest(), new MockHttpServletResponse()));
        assertEquals("redirect:/login", controller.setMarketingConsent(true, new MockHttpServletRequest()));
        verifyNoInteractions(authClient);
    }
}
