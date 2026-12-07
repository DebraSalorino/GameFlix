package com.gameflix.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The selected profile's play history ({@code /history}).
 *
 * <p>Where it sits: browser → <b>HistoryPageController</b> → {@link CatalogClient} → Catalog's
 * {@code GET /api/v1/play-history}. A 401 goes to {@link ServiceErrorHandler} (session expired).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 8.2 ("{@code GET /history}") and 8.4 (pages that need a
 * profile redirect to {@code /profiles}); REQ-CAT-007, 008.
 */
// @Controller: the method returns a template name (or "redirect:...").
@Controller
public class HistoryPageController {

    private final CatalogClient catalogClient;
    private final TokenCookie tokenCookie;
    private final ProfileCheck profileCheck;

    /**
     * @param catalogClient calls Catalog's play history
     * @param tokenCookie   reads the sign-in cookie
     * @param profileCheck  the "needs a profile" check (run 10)
     */
    public HistoryPageController(CatalogClient catalogClient, TokenCookie tokenCookie, ProfileCheck profileCheck) {
        this.catalogClient = catalogClient;
        this.tokenCookie = tokenCookie;
        this.profileCheck = profileCheck;
    }

    /**
     * The history, most recently played first; games that left the catalog are marked.
     *
     * @return the {@code history} template, or a redirect to {@code /login} or {@code /profiles}
     */
    // @GetMapping: handles GET for this path.
    @GetMapping("/history")
    public String history(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // A page that needs a profile sends the user to choose one first (SPEC-R2 8.4).
        if (!profileCheck.hasSelectedProfile(token)) {
            return "redirect:/profiles";
        }
        model.addAttribute("history", catalogClient.listHistory(token));
        return "history";
    }
}
