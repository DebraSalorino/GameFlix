package com.gameflix.web;

import com.gameflix.web.dto.AdminAccount;
import com.gameflix.web.dto.AdminSubscriptionView;
import com.gameflix.web.dto.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * The administrator's account pages: search, and one page per account that combines Auth's and
 * Subscription's answers, with Change region, Unlock, Cancel subscription and Create override.
 *
 * <p>Where it sits: browser → {@link AdminInterceptor} (administrators only, else the 404 page) →
 * <b>AdminAccountPageController</b> → {@link AuthClient} and {@link SubscriptionClient}. The two
 * services do not call each other for this; this page puts their answers side by side.
 *
 * <p>SECURITY: this class has no role check of its own; {@link AdminInterceptor} refuses every
 * {@code /admin/**} request from anyone but an administrator before a method here runs.
 *
 * <p>Satisfies docs/SPEC-R2.md section 8.3 ({@code /admin/accounts}; REQ-ADM-004 to 006, 017 to 023).
 */
// @Controller: the methods return template names (or "redirect:...").
@Controller
public class AdminAccountPageController {

    // How the override expiry is typed: "2026-12-20T00:00", in UTC.
    private static final DateTimeFormatter FORM_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final AuthClient authClient;
    private final SubscriptionClient subscriptionClient;
    private final TokenCookie tokenCookie;

    /**
     * @param authClient         account data and changes
     * @param subscriptionClient subscription data, cancel and overrides
     * @param tokenCookie        reads the sign-in cookie
     */
    public AdminAccountPageController(AuthClient authClient, SubscriptionClient subscriptionClient,
                                      TokenCookie tokenCookie) {
        this.authClient = authClient;
        this.subscriptionClient = subscriptionClient;
        this.tokenCookie = tokenCookie;
    }

    /**
     * The search page; with a query, its results.
     *
     * @param query   text to find in usernames and emails (optional)
     * @param request the browser's request (for the cookie)
     * @param model   the page's data
     * @return {@code admin/accounts}
     */
    // @GetMapping: handles GET. @RequestParam(required = false): the query is optional.
    @GetMapping("/admin/accounts")
    public String accounts(@RequestParam(required = false) String query, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        List<AdminAccount> accounts = List.of();
        String queryError = null;
        // No query yet: just the empty search form.
        if (query != null && !query.isBlank()) {
            try {
                accounts = authClient.adminSearchAccounts(token, query);
            } catch (HttpClientErrorException.BadRequest tooShort) {
                queryError = messageOf(tooShort, "Enter at least 2 characters");
            }
        }
        model.addAttribute("query", query);
        model.addAttribute("accounts", accounts);
        model.addAttribute("queryError", queryError);
        return "admin/accounts";
    }

    /**
     * One account: Auth's data, and Subscription's when it can be reached.
     *
     * @param userId  the account (from the path)
     * @param request the browser's request (for the cookie)
     * @param model   the page's data
     * @return {@code admin/account}
     */
    // @PathVariable: takes {userId} from the URL.
    @GetMapping("/admin/accounts/{userId}")
    public String account(@PathVariable Long userId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        model.addAttribute("account", authClient.adminGetAccount(token, userId));
        // If Subscription cannot answer, the page still shows Auth's data with a notice (idea.md).
        AdminSubscriptionView view = null;
        try {
            view = subscriptionClient.adminAccountView(token, userId);
        } catch (ResourceAccessException | HttpServerErrorException unavailable) {
            // Only "cannot be reached" or "broken" means unavailable (run 21 review); a 401 or a
            // mapping error still goes to ServiceErrorHandler. view stays null; the page shows a notice.
        }
        model.addAttribute("view", view);
        model.addAttribute("subscriptionUnavailable", view == null);
        model.addAttribute("regions", List.of("US", "EU", "UK"));
        return "admin/account";
    }

    /**
     * Changes the account's region (applies to the user's next token).
     *
     * @param userId  the account
     * @param region  US, EU or UK
     * @param request the browser's request (for the cookie)
     * @return a redirect to the account page with a notice
     */
    // @PostMapping: handles POST from the page's form.
    @PostMapping("/admin/accounts/{userId}/region")
    public String changeRegion(@PathVariable Long userId, @RequestParam String region, HttpServletRequest request) {
        try {
            authClient.adminChangeRegion(tokenCookie.read(request), userId, region);
        } catch (HttpClientErrorException.BadRequest refused) {
            return "redirect:/admin/accounts/" + userId + "?regionError";
        }
        return "redirect:/admin/accounts/" + userId + "?regionChanged";
    }

    /**
     * Unlocks the account at once.
     *
     * @param userId  the account
     * @param request the browser's request (for the cookie)
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/admin/accounts/{userId}/unlock")
    public String unlock(@PathVariable Long userId, HttpServletRequest request) {
        authClient.adminUnlock(tokenCookie.read(request), userId);
        return "redirect:/admin/accounts/" + userId + "?unlocked";
    }

    /**
     * Cancels the account's subscription (the user's own rule: only ACTIVE; access to period end).
     *
     * @param userId  the account
     * @param confirm "yes" when the confirmation box was ticked
     * @param request the browser's request (for the cookie)
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/admin/accounts/{userId}/cancel")
    public String cancel(@PathVariable Long userId, @RequestParam(required = false) String confirm,
                         HttpServletRequest request) {
        if (!"yes".equals(confirm)) {
            return "redirect:/admin/accounts/" + userId + "?cancelNeedsConfirm";
        }
        try {
            subscriptionClient.adminCancelSubscription(tokenCookie.read(request), userId);
        } catch (HttpClientErrorException.Conflict notActive) {
            return "redirect:/admin/accounts/" + userId + "?cancelError";
        }
        return "redirect:/admin/accounts/" + userId + "?canceled";
    }

    /**
     * Lets the account play one game until a moment, whatever its plan.
     *
     * @param userId    the account
     * @param gameId    the game's id (as typed; must be a number)
     * @param reason    why, 5 to 200 characters
     * @param expiresAt "2026-12-20T00:00", UTC, in the future
     * @param request   the browser's request (for the cookie)
     * @return a redirect to the account page with a notice
     */
    @PostMapping("/admin/accounts/{userId}/overrides")
    public String createOverride(@PathVariable Long userId, @RequestParam(required = false) String gameId,
                                 @RequestParam(required = false) String reason,
                                 @RequestParam(required = false) String expiresAt, HttpServletRequest request) {
        String errorPage = "redirect:/admin/accounts/" + userId + "?overrideError";
        if (gameId == null || expiresAt == null) {
            return errorPage;
        }
        String token = tokenCookie.read(request);
        try {
            Long game = Long.valueOf(gameId.trim());
            Instant expiry = LocalDateTime.parse(expiresAt.trim(), FORM_DATE_TIME).toInstant(ZoneOffset.UTC);
            // SECURITY: Subscription cannot check that the account exists (it does not call Auth,
            // rule E-1), so ask Auth here first: an override for an id nobody has yet would go to
            // whoever registers with it later (run 21 review). An unknown id → 404 page.
            authClient.adminGetAccount(token, userId);
            subscriptionClient.adminCreateOverride(token, userId, game, reason, expiry);
        } catch (NumberFormatException | DateTimeParseException | HttpClientErrorException.BadRequest refused) {
            // A malformed game id or date, or Subscription's 400 (short reason, past expiry).
            return errorPage;
        }
        return "redirect:/admin/accounts/" + userId + "?overrideCreated";
    }

    /**
     * @param error    a service's 4xx answer
     * @param fallback the text to show if it carries no message
     * @return the service's message, or the fallback
     */
    private static String messageOf(HttpClientErrorException error, String fallback) {
        ApiError body = error.getResponseBodyAs(ApiError.class);
        if (body != null && body.message() != null) {
            return body.message();
        }
        return fallback;
    }
}
