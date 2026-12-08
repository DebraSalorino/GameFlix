package com.gameflix.web;

import com.gameflix.web.dto.ActiveSession;
import com.gameflix.web.dto.ApiError;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.Invoice;
import com.gameflix.web.dto.ProfileInfo;
import com.gameflix.web.dto.TokenResult;
import com.gameflix.web.dto.UserProfile;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The account pages: register, sign in, sign out, and the account page with active sessions.
 *
 * <p>Where it sits: browser → <b>AccountPageController</b> → {@link AuthClient} and
 * {@link SubscriptionClient} → services; {@link TokenCookie} stores the token after login.
 *
 * <p>Satisfies docs/SPEC.md section 8, pages {@code /register}, {@code /login}, {@code /logout},
 * {@code /account} and {@code /account/sessions/{id}/end} (M-01, M-06).
 */
@Controller
public class AccountPageController {

    // How the cancel page writes the last day of access: "Dec 31, 2026" (English month, UTC).
    private static final DateTimeFormatter ACCESS_DATE =
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);

    private final AuthClient authClient;
    private final SubscriptionClient subscriptionClient;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient         register, login, /me
     * @param subscriptionClient subscription and sessions for the account page
     * @param tokenCookie        writes, reads and clears the sign-in cookie
     */
    public AccountPageController(AuthClient authClient, SubscriptionClient subscriptionClient, TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.subscriptionClient = subscriptionClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * Shows the empty registration form.
     *
     * @return the {@code register} template
     */
    @GetMapping("/register")
    public String registerForm() {
        return "register";
    }

    /**
     * Sends the registration form to the Auth Service.
     *
     * @return a redirect to {@code /login?registered}, or the form again with error text
     */
    // @PostMapping: handles the form's POST. Each @RequestParam is one form field, by its name.
    @PostMapping("/register")
    // @RequestParam(defaultValue = "false"): an unticked checkbox sends nothing, which means "no".
    public String register(@RequestParam String username, @RequestParam String email,
                           @RequestParam String password, @RequestParam String region,
                           @RequestParam(defaultValue = "false") boolean marketingConsent, Model model) {
        try {
            authClient.register(username, email, password, region, marketingConsent);
        } catch (HttpClientErrorException.BadRequest invalid) {
            // 400: show each field's problem next to that field. getResponseBodyAs reads the JSON body.
            ApiError error = invalid.getResponseBodyAs(ApiError.class);
            Map<String, String> fieldErrors = Map.of();
            String message = "Please correct the fields below.";
            if (error != null && error.errors() != null) {
                fieldErrors = error.errors();
            } else if (error != null && error.message() != null) {
                // A 400 about no single field (for example a reserved username, run 24): show its text.
                message = error.message();
            }
            return showRegisterFormAgain(model, username, email, region, fieldErrors, message);
        } catch (HttpClientErrorException.Conflict taken) {
            // 409: "Email already registered" or "Username already taken".
            ApiError error = taken.getResponseBodyAs(ApiError.class);
            String message = "That account already exists.";
            if (error != null && error.message() != null) {
                message = error.message();
            }
            return showRegisterFormAgain(model, username, email, region, Map.of(), message);
        }
        return "redirect:/login?registered";
    }

    /**
     * Shows the sign-in form (with a notice after registration, or after an expired session).
     *
     * @return the {@code login} template
     */
    @GetMapping("/login")
    public String loginForm() {
        return "login";
    }

    /**
     * Sends the sign-in form to the Auth Service and, on success, stores the token in the cookie.
     *
     * @return a redirect to the home page, or the form again with the generic error
     */
    @PostMapping("/login")
    public String login(@RequestParam String email, @RequestParam String password,
                        HttpServletResponse response, Model model) {
        TokenResult tokens;
        try {
            tokens = authClient.login(email, password);
        } catch (HttpClientErrorException.Unauthorized wrong) {
            // SECURITY: the generic message from Auth ("Invalid email or password"); this 401 is
            // handled here, so it does not trigger the "session expired" redirect.
            ApiError error = wrong.getResponseBodyAs(ApiError.class);
            String message = "Invalid email or password";
            if (error != null && error.message() != null) {
                message = error.message();
            }
            model.addAttribute("email", email);
            model.addAttribute("formError", message);
            return "login";
        } catch (HttpClientErrorException.BadRequest blank) {
            model.addAttribute("email", email);
            model.addAttribute("formError", "Enter your email and password.");
            return "login";
        }
        // SECURITY: both tokens go straight into HttpOnly cookies; they are never put on a page.
        tokenCookie.write(response, tokens.accessToken(), tokens.refreshToken());

        // Two or more profiles: ask "Who's playing?" first (docs/SPEC-R2.md section 8.2). With one,
        // the token already carries it, so go straight home.
        // The user is signed in either way: if this lookup fails, just go home.
        try {
            UserProfile me = authClient.me(tokens.accessToken());
            if (me != null && me.profileCount() >= 2) {
                return "redirect:/profiles";
            }
        } catch (RestClientException lookupFailed) {
            return "redirect:/";
        }
        return "redirect:/";
    }

    /**
     * Signs out: revokes the refresh token on the Auth Service and deletes both cookies.
     *
     * @return a redirect to the home page
     */
    @PostMapping("/logout")
    public String logout(HttpServletRequest request, HttpServletResponse response) {
        // End the sign-in on the Auth Service too (revokes the refresh token's family;
        // docs/SPEC-R2.md section 8.1). If that fails, the cookies are still cleared below.
        String refreshToken = tokenCookie.readRefresh(request);
        if (refreshToken != null) {
            try {
                authClient.logout(refreshToken);
            } catch (RestClientException authUnavailable) {
                // Signing out of this browser must not depend on the Auth Service answering.
            }
        }
        tokenCookie.clear(response);
        return "redirect:/";
    }

    /**
     * The account page: username, email, region, plan and period end, and the active sessions.
     *
     * @return the {@code account} template, or a redirect to {@code /login} when not signed in
     */
    @GetMapping("/account")
    public String account(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // Role and region come from /api/users/me, never from decoding the token here.
        UserProfile user = authClient.me(token);
        Optional<CurrentSubscription> subscription = subscriptionClient.currentSubscription(token);
        List<ActiveSession> sessions = subscriptionClient.listSessions(token);

        // The billing history (docs/SPEC-R2.md section 8.2): every invoice, newest first.
        List<Invoice> invoices = subscriptionClient.listInvoices(token);

        model.addAttribute("user", user);
        // orElse(null): the template shows "No plan yet" when there is no subscription.
        model.addAttribute("subscription", subscription.orElse(null));
        // Profile names for the sessions table (run 18): id → name of this account's profiles.
        Map<Long, String> profileNames = new HashMap<>();
        if (user != null) {
            for (ProfileInfo profile : authClient.listProfiles(token, user.id())) {
                profileNames.put(profile.profileId(), profile.name());
            }
        }

        model.addAttribute("sessions", sessions);
        model.addAttribute("profileNames", profileNames);
        model.addAttribute("invoices", invoices);
        return "account";
    }

    /**
     * "Update payment": simulated Pay and Decline for a GRACE or PAST_DUE subscription
     * (docs/SPEC-R2.md section 8.2).
     *
     * @return the {@code payment} template, or a redirect to {@code /account} or {@code /login}
     */
    @GetMapping("/account/payment")
    public String paymentPage(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Optional<CurrentSubscription> subscription = subscriptionClient.currentSubscription(token);
        // Only a subscription that owes a payment has this page.
        if (subscription.isEmpty() || !owesPayment(subscription.get())) {
            return "redirect:/account";
        }
        model.addAttribute("subscription", subscription.get());
        return "payment";
    }

    /**
     * Sends the simulated payment result (docs/SPEC-R2.md section 7.4).
     *
     * @param outcome PAID or DECLINED (from the button pressed)
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/account/payment")
    public String recoverPayment(@RequestParam String outcome, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            subscriptionClient.recoverPayment(token, outcome);
        } catch (HttpClientErrorException.Conflict nothingOwed) {
            // 409 "This subscription has no payment to recover": just show the account.
            return "redirect:/account";
        }
        if ("PAID".equals(outcome)) {
            return "redirect:/account?recovered";
        }
        return "redirect:/account?paymentDeclined";
    }

    /**
     * The account page's switch "Simulation only: make my next payment fail" (D-68).
     *
     * @param failing true when the box is ticked (an unticked box sends nothing → false)
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/account/payment-method")
    public String setPaymentMethod(@RequestParam(defaultValue = "false") boolean failing, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        String status = "OK";
        if (failing) {
            status = "FAILING";
        }
        subscriptionClient.setSimulatedPaymentMethod(token, status);
        return "redirect:/account?paymentMethodSaved";
    }

    /**
     * @param subscription a current subscription
     * @return true when it is GRACE or PAST_DUE (a renewal payment failed)
     */
    private static boolean owesPayment(CurrentSubscription subscription) {
        return "GRACE".equals(subscription.status()) || "PAST_DUE".equals(subscription.status());
    }

    /**
     * The confirmation step before canceling: names the plan and the date access ends
     * (docs/SPEC-R2.md sections 7.3 and 8.2).
     *
     * @return the {@code cancel-confirm} template, or a redirect to {@code /account} or {@code /login}
     */
    @GetMapping("/account/cancel")
    public String cancelConfirm(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        Optional<CurrentSubscription> subscription = subscriptionClient.currentSubscription(token);
        // Only an ACTIVE plan can be canceled; anything else goes back to the account page
        // (run 15 review: the button would only end in "Only an active subscription ...").
        if (subscription.isEmpty() || !"ACTIVE".equals(subscription.get().status())) {
            return "redirect:/account";
        }
        model.addAttribute("subscription", subscription.get());
        // "Dec 31, 2026" in English and UTC, whatever the browser's language (run 15 review).
        model.addAttribute("accessUntil", ACCESS_DATE.format(subscription.get().periodEnd()));
        return "cancel-confirm";
    }

    /**
     * Cancels at the end of the period, after the confirmation.
     *
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/account/cancel")
    public String cancel(HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            subscriptionClient.cancel(token);
        } catch (HttpClientErrorException.Conflict notActive) {
            // 409 "Only an active subscription can be canceled".
            return "redirect:/account?cancelError";
        }
        return "redirect:/account?canceled";
    }

    /**
     * Ends one play session from the account page's table.
     *
     * @return a redirect back to the account page
     */
    @PostMapping("/account/sessions/{sessionId}/end")
    public String endSession(@PathVariable Long sessionId, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        subscriptionClient.endSession(token, sessionId);
        return "redirect:/account?ended";
    }

    /**
     * Changes the password from the account page's Security section. On success the user is signed
     * out everywhere and asked to sign in with the new password (docs/SPEC-R2.md sections 4.3, 8.2).
     *
     * @param currentPassword the password now in use
     * @param newPassword     the new password
     * @param request         the browser's request (for the cookie)
     * @param response        the response (both cookies are deleted on success)
     * @return {@code /login?passwordChanged}, or the account page with an error code
     */
    @PostMapping("/account/password")
    public String changePassword(@RequestParam String currentPassword, @RequestParam String newPassword,
                                 HttpServletRequest request, HttpServletResponse response) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            authClient.changePassword(token, currentPassword, newPassword);
        } catch (HttpClientErrorException.BadRequest refused) {
            // Wrong current password, or a new password that breaks the 12-to-64 rule. The code in
            // the address picks the message on the account page (no session to carry it).
            // The body is {"message":"..."}; looking for the fixed text is enough here.
            String body = refused.getResponseBodyAsString();
            if (body.contains("Current password is incorrect")) {
                return "redirect:/account?passwordError=current";
            }
            return "redirect:/account?passwordError=invalid";
        }
        // SECURITY: every refresh token was revoked; forget this browser's tokens too.
        tokenCookie.clear(response);
        return "redirect:/login?passwordChanged";
    }

    /**
     * Turns marketing consent on or off from the account page's Privacy section
     * (docs/SPEC-R2.md sections 4.5, 8.2).
     *
     * @param granted true to agree, false to withdraw
     * @param request the browser's request (for the cookie)
     * @return the account page with a confirmation
     */
    @PostMapping("/account/marketing-consent")
    public String setMarketingConsent(@RequestParam boolean granted, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        authClient.setMarketingConsent(token, granted);
        return "redirect:/account?consentSaved";
    }

    /**
     * Re-shows the registration form with what the user typed (never the password) and the errors.
     *
     * @return the {@code register} template
     */
    private String showRegisterFormAgain(Model model, String username, String email, String region,
                                         Map<String, String> fieldErrors, String formError) {
        model.addAttribute("username", username);
        model.addAttribute("email", email);
        model.addAttribute("region", region);
        model.addAttribute("fieldErrors", fieldErrors);
        model.addAttribute("formError", formError);
        return "register";
    }
}
