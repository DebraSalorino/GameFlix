package com.gameflix.subscription;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * {@code GET /api/v1/internal/users/{userId}/renewing-subscription}: tells Auth's anonymization job
 * whether a deleted account still has a subscription that would renew, so it is not anonymized
 * while it is still being charged (run 24 review).
 *
 * <p>Where it sits: SecurityConfig lets only a SERVICE token through on {@code /api/v1/internal/**};
 * then <b>controller</b> → {@link SubscriptionService#hasRenewingSubscription}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 (REQ-DAT-009) and D-71.
 */
// @RestController: the return value is written as JSON.
@RestController
public class InternalSubscriptionCheckController {

    private final SubscriptionService subscriptionService;

    /** @param subscriptionService answers the question */
    public InternalSubscriptionCheckController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    /**
     * @param caller the SERVICE token's identity; its subject is the user the call is about
     * @param userId the user (from the path)
     * @return 200 {@code {"renewing": true|false}}; 403 when the path and the token name different users
     */
    // @GetMapping: handles GET. @AuthenticationPrincipal: built from the token. @PathVariable: from the URL.
    @GetMapping("/api/v1/internal/users/{userId}/renewing-subscription")
    public Map<String, Boolean> renewingSubscription(@AuthenticationPrincipal CurrentUser caller,
                                                     @PathVariable Long userId) {
        // SECURITY: a SERVICE token is minted for one user (its subject, D-71); it is good for that
        // user only.
        if (!userId.equals(caller.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This token is for another user");
        }
        return Map.of("renewing", subscriptionService.hasRenewingSubscription(userId));
    }
}
