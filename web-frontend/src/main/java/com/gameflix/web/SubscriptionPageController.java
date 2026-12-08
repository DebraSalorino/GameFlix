package com.gameflix.web;

import com.gameflix.web.dto.ApiError;
import com.gameflix.web.dto.CheckoutResult;
import com.gameflix.web.dto.CurrentSubscription;
import com.gameflix.web.dto.GameDetail;
import com.gameflix.web.dto.PlanInfo;
import com.gameflix.web.dto.StartedSession;
import com.gameflix.web.dto.UpgradeResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The plan, checkout, simulated payment and play pages.
 *
 * <p>Where it sits: browser → <b>SubscriptionPageController</b> → {@link SubscriptionClient} →
 * Subscription Service (which calls Catalog for play requests).
 *
 * <p>Satisfies docs/SPEC.md section 8, pages {@code /plans}, {@code /checkout},
 * {@code /checkout/{id}/pay} and {@code POST /play/{gameId}} (M-04, M-05).
 */
@Controller
public class SubscriptionPageController {

    // The acknowledgement text, exactly as docs/SPEC.md section 8 requires.
    static final String WITHDRAWAL_TEXT = "I request that GameFlix begin providing service immediately. "
            + "I understand that I lose my 14-day right of withdrawal once the service begins.";

    // "Dec 31, 2026": English month names, in UTC.
    private static final DateTimeFormatter PLAN_CHANGE_DATE =
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC);

    // What the heartbeat route answers when the sign-in has run out.
    private static final String SIGN_IN_AGAIN = "Please sign in again";

    private final SubscriptionClient subscriptionClient;
    private final TokenCookie tokenCookie;
    // For the playing page's cover (run 36).
    private final CatalogClient catalogClient;

    /**
     * @param subscriptionClient the Subscription Service
     * @param tokenCookie        reads the sign-in cookie
     */
    public SubscriptionPageController(SubscriptionClient subscriptionClient, TokenCookie tokenCookie,
                                      CatalogClient catalogClient) {
        this.subscriptionClient = subscriptionClient;
        this.tokenCookie = tokenCookie;
        this.catalogClient = catalogClient;
    }

    /**
     * The three plans with monthly and annual prices in the account's currency (USD when not signed in).
     *
     * @return the {@code plans} template
     */
    @GetMapping("/plans")
    public String plans(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        List<PlanInfo> plans = subscriptionClient.listPlans(token);
        model.addAttribute("plans", plans);
        // "Includes Essential and Premium games" for each plan (run 36).
        model.addAttribute("planIncludes", includesLines(plans));
        // With a current subscription the page offers plan changes instead of checkout (run 17).
        if (token != null) {
            Optional<CurrentSubscription> current = subscriptionClient.currentSubscription(token);
            if (current.isPresent()) {
                model.addAttribute("current", current.get());
                if (current.get().pendingChange() != null) {
                    model.addAttribute("pendingChangeOn", PLAN_CHANGE_DATE.format(current.get().pendingChange().effectiveAt()));
                }
            }
        }
        return "plans";
    }

    /**
     * The upgrade page: the prorated amount for the rest of the period with simulated Pay and
     * Decline (docs/SPEC-R2.md sections 7.5 and 8.2).
     *
     * @param planId the higher plan
     * @return the {@code upgrade} template, or a redirect
     */
    @GetMapping("/plans/{planId}/upgrade")
    public String upgradePage(@PathVariable Long planId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            model.addAttribute("quote", subscriptionClient.upgradeQuote(token, planId));
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict notPossible) {
            // Not a higher plan (400) or no active subscription (409).
            return "redirect:/plans?changeError";
        }
        return "upgrade";
    }

    /**
     * Sends the simulated upgrade payment (docs/SPEC-R2.md section 7.5).
     *
     * @param planId  the higher plan
     * @param outcome PAID or DECLINED (from the button pressed)
     * @return a redirect with a notice
     */
    @PostMapping("/plans/{planId}/upgrade")
    public String upgrade(@PathVariable Long planId, @RequestParam String outcome, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        UpgradeResult result;
        try {
            result = subscriptionClient.upgrade(token, planId, outcome);
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict notPossible) {
            return "redirect:/plans?changeError";
        }
        if (result != null && "DECLINED".equals(result.status())) {
            return "redirect:/plans?upgradeDeclined";
        }
        return "redirect:/account?upgraded";
    }

    /**
     * "Switch at renewal": schedules a downgrade for the end of the period.
     *
     * @param planId the lower plan
     * @return a redirect with a notice
     */
    @PostMapping("/plans/{planId}/switch-at-renewal")
    public String switchAtRenewal(@PathVariable Long planId, HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            subscriptionClient.schedulePendingChange(token, planId);
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.Conflict notPossible) {
            return "redirect:/plans?changeError";
        }
        return "redirect:/plans?switchScheduled";
    }

    /**
     * "Keep my current plan": removes the scheduled downgrade.
     *
     * @return a redirect with a notice
     */
    @PostMapping("/plans/pending-change/cancel")
    public String keepCurrentPlan(HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            subscriptionClient.cancelPendingChange(token);
        } catch (HttpClientErrorException.NotFound nothingScheduled) {
            // Already gone: the page shows the same thing either way.
        }
        return "redirect:/plans?switchCanceled";
    }

    /**
     * The checkout page for the chosen plan and interval, with the acknowledgement box unticked.
     *
     * @param planId   the chosen plan
     * @param interval MONTHLY or ANNUAL
     * @return the {@code checkout} template, or a redirect (to sign in, or back to the plans)
     */
    @GetMapping("/checkout")
    public String checkoutForm(@RequestParam Long planId, @RequestParam String interval,
                               HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        return showCheckout(token, planId, interval, null, null, model);
    }

    /**
     * Starts the checkout. On success the browser goes to the simulated payment page.
     *
     * @param withdrawalAcknowledged true only when the box was ticked (an unticked box sends nothing)
     * @return a redirect to {@code /checkout/{id}/pay}, or the checkout page again with the error
     */
    @PostMapping("/checkout")
    public String checkout(@RequestParam Long planId, @RequestParam String interval,
                           @RequestParam(defaultValue = "false") boolean withdrawalAcknowledged,
                           HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        CheckoutResult result;
        try {
            result = subscriptionClient.checkout(token, planId, interval, withdrawalAcknowledged);
        } catch (HttpClientErrorException.BadRequest notAcknowledged) {
            // 400: show the service's message ("You must accept the withdrawal acknowledgement")
            // next to the checkbox.
            return showCheckout(token, planId, interval, messageOf(notAcknowledged), null, model);
        } catch (HttpClientErrorException.Conflict alreadyActive) {
            // 409: "You already have a subscription" (the service's own text, docs/SPEC-R2.md 7.2).
            return showCheckout(token, planId, interval, null, messageOf(alreadyActive), model);
        }
        // The payment page's address is built here from the id, not copied from the response.
        return "redirect:/checkout/" + result.subscriptionId() + "/pay";
    }

    /**
     * The simulated payment page with Pay and Decline buttons.
     *
     * @return the {@code pay} template, or a redirect to sign in
     */
    @GetMapping("/checkout/{subscriptionId}/pay")
    public String payForm(@PathVariable Long subscriptionId, HttpServletRequest request, Model model) {
        if (tokenCookie.read(request) == null) {
            return "redirect:/login";
        }
        model.addAttribute("subscriptionId", subscriptionId);
        return "pay";
    }

    /**
     * Sends the button pressed (Pay or Decline) to the Subscription Service.
     *
     * @param outcome PAID or DECLINED, from the button's value
     * @return PAID: a redirect to the account page; DECLINED: back to the plans; error: the pay page
     */
    @PostMapping("/checkout/{subscriptionId}/pay")
    public String pay(@PathVariable Long subscriptionId, @RequestParam String outcome,
                      HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // Only the two button values are passed on.
        if (!"PAID".equals(outcome) && !"DECLINED".equals(outcome)) {
            return "redirect:/checkout/" + subscriptionId + "/pay";
        }
        try {
            subscriptionClient.confirmPayment(token, subscriptionId, outcome);
        } catch (HttpClientErrorException.Conflict | HttpClientErrorException.Forbidden refused) {
            // 409 already paid or declined; 403 someone else's checkout.
            model.addAttribute("subscriptionId", subscriptionId);
            model.addAttribute("formError", messageOf(refused));
            return "pay";
        }
        if ("PAID".equals(outcome)) {
            return "redirect:/account?paid";
        }
        return "redirect:/plans?declined";
    }

    /**
     * The line under each plan's price that says which games it covers (run 36): the plan's own
     * tier and every lower one, by name, for example "Includes Essential and Premium games".
     *
     * @param plans the plans, lowest tier first (as Subscription lists them)
     * @return plan id → the line
     */
    static Map<Long, String> includesLines(List<PlanInfo> plans) {
        Map<Long, String> lines = new HashMap<>();
        if (plans == null) {
            return lines;
        }
        for (PlanInfo plan : plans) {
            List<String> names = new ArrayList<>();
            for (PlanInfo other : plans) {
                if (other.tierRank() <= plan.tierRank()) {
                    names.add(other.name());
                }
            }
            lines.put(plan.planId(), "Includes " + joinNames(names) + " games");
        }
        return lines;
    }

    /**
     * Joins names the way a sentence does: "A", "A and B", "A, B and C".
     *
     * @param names one or more names
     * @return the joined text
     */
    static String joinNames(List<String> names) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0 && i == names.size() - 1) {
                text.append(" and ");
            } else if (i > 0) {
                text.append(", ");
            }
            text.append(names.get(i));
        }
        return text.toString();
    }

    /**
     * The game's cover for the playing page (run 36). The picture is an extra: if Catalog does
     * not answer, answers 404 (a hidden game) or answers nothing, the page shows no picture and
     * the session still runs.
     *
     * @param gameId the game being played
     * @return the cover address, or null
     */
    private String playCover(Long gameId) {
        try {
            GameDetail game = catalogClient.getGame(gameId);
            if (game == null) {
                return null;
            }
            return game.coverUrl();
        } catch (RestClientException noCover) {
            return null;
        }
    }

    /**
     * Asks to play a game. Granted: "Now playing {title}" with an End session button. Denied: the
     * message for the reason code with a link that fits it.
     *
     * @return the {@code play} template, or a redirect to sign in
     */
    @PostMapping("/play/{gameId}")
    public String play(@PathVariable Long gameId, HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            // The browser's description goes with the session (account page; run 18).
            String device = deviceFrom(request.getHeader(HttpHeaders.USER_AGENT));
            StartedSession session = subscriptionClient.startSession(token, gameId, device);
            model.addAttribute("playSession", session);
            model.addAttribute("playCover", playCover(gameId));
        } catch (HttpClientErrorException.Conflict noProfileSelected) {
            // 409 "Choose a profile first": playing needs a profile (docs/SPEC-R2.md section 8.4).
            return "redirect:/profiles";
        } catch (HttpClientErrorException.Forbidden denied) {
            // 403 {"reasonCode","message"}: show the message and the link that helps.
            ApiError error = denied.getResponseBodyAs(ApiError.class);
            String reasonCode = null;
            String message = "You cannot play this game right now.";
            if (error != null) {
                reasonCode = error.reasonCode();
                message = error.message();
            }
            model.addAttribute("deniedMessage", message);
            model.addAttribute("reasonCode", reasonCode);
            addHelpLink(model, reasonCode);
        }
        model.addAttribute("gameId", gameId);
        return "play";
    }

    /**
     * Picks the link shown under a denial: plans for NO_SUBSCRIPTION and TIER_TOO_LOW, the account
     * page for SESSION_LIMIT, the catalog otherwise (docs/SPEC.md section 8).
     */
    private void addHelpLink(Model model, String reasonCode) {
        String url = "/";
        String text = "Back to the catalog";
        if ("NO_SUBSCRIPTION".equals(reasonCode) || "TIER_TOO_LOW".equals(reasonCode)) {
            url = "/plans";
            text = "See the plans";
        } else if ("SESSION_LIMIT".equals(reasonCode)) {
            url = "/account";
            text = "Go to your account to end a session";
        }
        model.addAttribute("helpUrl", url);
        model.addAttribute("helpText", text);
    }

    /**
     * Fills the checkout page's model: the chosen plan (with its price in the account's currency),
     * the interval, the acknowledgement text and any error.
     *
     * @return the {@code checkout} template, or a redirect to the plans if the plan id is unknown
     */
    private String showCheckout(String token, Long planId, String interval, String acknowledgementError,
                                String formError, Model model) {
        PlanInfo chosenPlan = null;
        List<PlanInfo> plans = subscriptionClient.listPlans(token);
        for (PlanInfo plan : plans) {
            if (plan.planId().equals(planId)) {
                chosenPlan = plan;
            }
        }
        if (chosenPlan == null) {
            return "redirect:/plans";
        }
        model.addAttribute("plan", chosenPlan);
        model.addAttribute("interval", interval);
        model.addAttribute("withdrawalText", WITHDRAWAL_TEXT);
        model.addAttribute("acknowledgementError", acknowledgementError);
        model.addAttribute("formError", formError);
        return "checkout";
    }

    /**
     * @param ex a 4xx answer from the Subscription Service
     * @return its {@code message}, or a plain fallback when the body cannot be read
     */
    private String messageOf(HttpClientErrorException ex) {
        ApiError error = ex.getResponseBodyAs(ApiError.class);
        if (error == null || error.message() == null) {
            return "Something went wrong. Please try again.";
        }
        return error.message();
    }

    /**
     * The playing page's heartbeat (docs/SPEC-R2.md section 8.5): heartbeat.js posts here every
     * 60 seconds; this forwards to Subscription with the cookie's token and passes the answer back
     * as JSON, so the script can tell "keep going" (200) from "access lost" (403) and "ended" (409).
     *
     * @param sessionId the session (from the path)
     * @return the status and JSON body for the script
     */
    // @PostMapping: handles POST. @ResponseBody is not needed: a ResponseEntity is written as is.
    @PostMapping("/play/sessions/{sessionId}/heartbeat")
    public ResponseEntity<String> heartbeat(@PathVariable Long sessionId, HttpServletRequest request) {
        // SECURITY: the token stays on the server; the script only ever sees the cookie-less
        // answer, never the token itself (D-98).
        String token = tokenCookie.read(request);
        if (token == null) {
            return json(HttpStatus.UNAUTHORIZED, SIGN_IN_AGAIN);
        }
        try {
            String body = subscriptionClient.heartbeat(token, sessionId);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body);
        } catch (HttpClientErrorException.Unauthorized expired) {
            return json(HttpStatus.UNAUTHORIZED, SIGN_IN_AGAIN);
        } catch (HttpClientErrorException clientError) {
            // 403 {"reasonCode","message"}, 409 {"message"} and any other 4xx: Subscription's own
            // words and status; the script stops on every 4xx (run 18 review).
            return ResponseEntity.status(clientError.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                    .body(clientError.getResponseBodyAsString());
        } catch (RestClientException serviceDown) {
            // 5xx or unreachable: the script simply tries again next time.
            return json(HttpStatus.SERVICE_UNAVAILABLE, "GameFlix cannot reach one of its services. Please try again.");
        }
    }

    /**
     * A short description of the browser from its User-Agent header, for example "Chrome on
     * macOS" (docs/SPEC-R2.md section 8.2). The order of the checks matters: Edge also says
     * "Chrome", Chrome also says "Safari", an iPhone also says "Mac OS X", Android also says "Linux".
     *
     * @param userAgent the header's value, possibly missing
     * @return "{Browser} on {system}", at most 200 characters, or "Unknown device"
     */
    static String deviceFrom(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Unknown device";
        }
        String browser = "Browser";
        if (userAgent.contains("Edg/")) {
            browser = "Edge";
        } else if (userAgent.contains("Firefox/")) {
            browser = "Firefox";
        } else if (userAgent.contains("Chrome/") || userAgent.contains("CriOS/")) {
            browser = "Chrome";
        } else if (userAgent.contains("Safari/")) {
            browser = "Safari";
        }
        String system = "unknown system";
        if (userAgent.contains("iPhone") || userAgent.contains("iPad")) {
            system = "iOS";
        } else if (userAgent.contains("Android")) {
            system = "Android";
        } else if (userAgent.contains("Windows")) {
            system = "Windows";
        } else if (userAgent.contains("Mac OS X") || userAgent.contains("Macintosh")) {
            system = "macOS";
        } else if (userAgent.contains("Linux")) {
            system = "Linux";
        }
        String device = browser + " on " + system;
        // The column holds 200 characters; this text is always shorter, but never trust that.
        if (device.length() > 200) {
            device = device.substring(0, 200);
        }
        return device;
    }

    /**
     * Builds a small JSON answer for heartbeat.js with one fixed message.
     *
     * @param status  the HTTP status
     * @param message the message for the script
     * @return a JSON answer {@code {"message": ...}}
     */
    private static ResponseEntity<String> json(HttpStatus status, String message) {
        // The messages are fixed texts without quotes, so plain concatenation is safe JSON.
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\":\"" + message + "\"}");
    }
}
