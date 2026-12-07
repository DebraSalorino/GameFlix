package com.gameflix.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;

/**
 * The favorites page ({@code /favorites}) and the small forms that add or remove a favorite from
 * the catalog cards and the game page.
 *
 * <p>Where it sits: browser → <b>FavoritePageController</b> → {@link CatalogClient} → Catalog's
 * {@code /api/v1/favorites}. A 401 goes to {@link ServiceErrorHandler} (session expired).
 *
 * <p>Satisfies docs/SPEC-R2.md sections 8.2 ("{@code GET /favorites}"; favorite buttons) and 8.4
 * (pages that need a profile redirect to {@code /profiles}); REQ-CAT-012, 013.
 */
// @Controller: the methods return template names (or "redirect:...").
@Controller
public class FavoritePageController {

    private final CatalogClient catalogClient;
    private final TokenCookie tokenCookie;
    private final ProfileCheck profileCheck;

    /**
     * @param catalogClient calls Catalog's favorites endpoints
     * @param tokenCookie   reads the sign-in cookie
     * @param profileCheck  the "needs a profile" check (run 10)
     */
    public FavoritePageController(CatalogClient catalogClient, TokenCookie tokenCookie, ProfileCheck profileCheck) {
        this.catalogClient = catalogClient;
        this.tokenCookie = tokenCookie;
        this.profileCheck = profileCheck;
    }

    /**
     * The selected profile's favorites; unavailable games are greyed with "No longer available".
     *
     * @return the {@code favorites} template, or a redirect to {@code /login} or {@code /profiles}
     */
    // @GetMapping: handles GET for this path.
    @GetMapping("/favorites")
    public String favorites(HttpServletRequest request, Model model) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        // A page that needs a profile sends the user to choose one first (SPEC-R2 8.4).
        if (!profileCheck.hasSelectedProfile(token)) {
            return "redirect:/profiles";
        }
        model.addAttribute("favorites", catalogClient.listFavorites(token));
        return "favorites";
    }

    /**
     * Adds a favorite, then goes back to the page the form was on.
     *
     * @param gameId   the game (from the path)
     * @param returnTo the page to go back to, for example {@code /?genre=Puzzle}
     * @return a redirect back, or to {@code /login} or {@code /profiles}
     */
    // @PostMapping: handles POST. @PathVariable: takes {gameId} from the URL.
    // @RequestParam(required = false): the form field may be missing.
    @PostMapping("/favorites/{gameId}")
    public String addFavorite(@PathVariable Long gameId, @RequestParam(required = false) String returnTo,
                              HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            catalogClient.addFavorite(token, gameId);
        } catch (HttpClientErrorException.Conflict noProfileSelected) {
            return "redirect:/profiles";
        } catch (HttpClientErrorException.NotFound leftTheCatalog) {
            // The game left the catalog after the page was shown: just go back (run 13 review).
            return "redirect:" + safeReturnTo(returnTo);
        }
        return "redirect:" + safeReturnTo(returnTo);
    }

    /**
     * Removes a favorite, then goes back to the page the form was on.
     *
     * @param gameId   the game
     * @param returnTo the page to go back to
     * @return a redirect back, or to {@code /login} or {@code /profiles}
     */
    @PostMapping("/favorites/{gameId}/remove")
    public String removeFavorite(@PathVariable Long gameId, @RequestParam(required = false) String returnTo,
                                 HttpServletRequest request) {
        String token = tokenCookie.read(request);
        if (token == null) {
            return "redirect:/login";
        }
        try {
            catalogClient.removeFavorite(token, gameId);
        } catch (HttpClientErrorException.Conflict noProfileSelected) {
            return "redirect:/profiles";
        }
        return "redirect:" + safeReturnTo(returnTo);
    }

    /**
     * SECURITY: only a path on this site may be a redirect target ("/..." but not "//...", which a
     * browser reads as another site), so the form cannot be used to send users elsewhere. A
     * backslash or a control character (a browser may drop a tab and read "/\t/evil" as "//evil")
     * is refused too, and so is "{", which Spring's "redirect:" would treat as a placeholder
     * (run 13 review).
     *
     * @param returnTo the form's value, possibly missing
     * @return that path, or {@code /favorites}
     */
    private static String safeReturnTo(String returnTo) {
        if (returnTo == null || !returnTo.startsWith("/") || returnTo.startsWith("//")) {
            return "/favorites";
        }
        for (int i = 0; i < returnTo.length(); i++) {
            char c = returnTo.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\' || c == '{' || c == '}') {
                return "/favorites";
            }
        }
        return returnTo;
    }
}
