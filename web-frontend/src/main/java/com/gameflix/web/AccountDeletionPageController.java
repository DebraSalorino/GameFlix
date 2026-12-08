package com.gameflix.web;

import com.gameflix.web.dto.ApiError;
import com.gameflix.web.dto.DeletionResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;

/**
 * Deleting an account and restoring it: the confirmation form, the page that shows the recovery
 * code once, and the recovery form (linked from the sign-in page).
 *
 * <p>Where it sits: browser → <b>AccountDeletionPageController</b> → {@link AuthClient}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.6 and 8.2.
 */
// @Controller: the methods return template names (or "redirect:...").
@Controller
public class AccountDeletionPageController {

    private final AuthClient authClient;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient  requests deletion and recovery
     * @param tokenCookie reads and clears the sign-in cookies
     */
    public AccountDeletionPageController(AuthClient authClient, TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * The confirmation form.
     *
     * @param request  the browser's request (for the cookie)
     * @param response the response (gains Cache-Control: no-store)
     * @return {@code account-delete}, or a redirect to sign in
     */
    // @GetMapping: handles GET.
    @GetMapping("/account/delete")
    public String deleteForm(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (tokenCookie.read(request) == null) {
            return "redirect:/login";
        }
        return "account-delete";
    }

    /**
     * Deletes the account; on success signs the browser out and shows the recovery code once.
     *
     * @param password        the password as typed
     * @param confirmUsername the username as typed
     * @param request         the browser's request (for the cookie)
     * @param response        the response (cookies cleared, no-store)
     * @param model           the page's data
     * @return {@code account-deleted}, the form again with the message, or a redirect to sign in
     */
    // @PostMapping: handles POST. @RequestParam(required = false): an empty field reaches Auth, which answers 400.
    @PostMapping("/account/delete")
    public String delete(@RequestParam(required = false) String password,
                         @RequestParam(required = false) String confirmUsername,
                         HttpServletRequest request, HttpServletResponse response, Model model) {
        // SECURITY: the code page must not be kept by a browser or proxy cache.
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            DeletionResult result = authClient.requestDeletion(token, password, confirmUsername);
            // The account can no longer sign in: sign this browser out too, and show this page with
            // the signed-out navigation (the shared advice read the old cookie before this ran).
            tokenCookie.clear(response);
            model.addAttribute("signedIn", false);
            model.addAttribute("isAdmin", false);
            model.addAttribute("currentProfile", null);
            model.addAttribute("graceEndsOn", null);
            model.addAttribute("recoveryCode", result.recoveryCode());
            model.addAttribute("recoverableUntil", result.recoverableUntil());
            return "account-deleted";
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict refused) {
            // Wrong password or username (400), or a subscription to cancel first (409).
            model.addAttribute("formError", messageOf(refused, "Please check the form."));
            return "account-delete";
        }
    }

    /**
     * The recovery form. Public: a deleted account cannot sign in.
     *
     * @param response the response (gains Cache-Control: no-store)
     * @return {@code account-recover}
     */
    @GetMapping("/account/recover")
    public String recoverForm(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return "account-recover";
    }

    /**
     * Restores the account with the code.
     *
     * @param username     the username as typed
     * @param recoveryCode the code as typed
     * @param response     the response (gains Cache-Control: no-store)
     * @param model        the page's data
     * @return a redirect to the sign-in page, or the form again with the message
     */
    @PostMapping("/account/recover")
    public String recover(@RequestParam(required = false) String username,
                          @RequestParam(required = false) String recoveryCode,
                          HttpServletResponse response, Model model) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        try {
            authClient.recoverAccount(username, recoveryCode);
        } catch (HttpClientErrorException.BadRequest notValid) {
            model.addAttribute("formError", "That recovery code is not valid");
            model.addAttribute("username", username);
            return "account-recover";
        }
        return "redirect:/login?recovered";
    }

    /**
     * @param error    Auth's 4xx answer
     * @param fallback the text to show if it carries no message
     * @return Auth's message, or the fallback
     */
    private static String messageOf(HttpClientErrorException error, String fallback) {
        ApiError body = error.getResponseBodyAs(ApiError.class);
        if (body != null && body.message() != null) {
            return body.message();
        }
        return fallback;
    }
}
