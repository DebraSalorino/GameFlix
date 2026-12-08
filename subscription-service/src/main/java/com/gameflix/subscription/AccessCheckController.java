package com.gameflix.subscription;

import com.gameflix.subscription.dto.AccessCheckResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Explains, without playing, why the caller can or cannot play a game (run 34): the game page's
 * "Your access" checklist reads it.
 *
 * <p>Where it sits: web frontend → <b>AccessCheckController</b> →
 * {@link EntitlementService#explain} → Catalog (the rules) and the repositories.
 *
 * <p>Needs a valid token (SecurityConfig: every path not listed as public); no profile is needed.
 */
// @RestController: methods return data that Spring writes as JSON.
@RestController
public class AccessCheckController {

    private final EntitlementService entitlementService;

    /**
     * @param entitlementService the access decision
     */
    public AccessCheckController(EntitlementService entitlementService) {
        this.entitlementService = entitlementService;
    }

    /**
     * {@code GET /api/v1/access-check?gameId=5}.
     *
     * @param user                the caller, from the verified token
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @param gameId              the game
     * @return 200 with the decision and the five conditions; 404 unknown or unpublished game;
     *         503 if Catalog cannot be reached; 401 without a token
     */
    // @RequestParam: the gameId query parameter (400 when missing or not a number).
    @GetMapping("/api/v1/access-check")
    public AccessCheckResponse check(@AuthenticationPrincipal CurrentUser user,
                                     @RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader,
                                     @RequestParam Long gameId) {
        return entitlementService.explain(user, gameId, authorizationHeader);
    }
}
