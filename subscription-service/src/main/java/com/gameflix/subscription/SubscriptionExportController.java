package com.gameflix.subscription;

import com.gameflix.subscription.dto.SubscriptionExportResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/me/export}: the caller's own Subscription data, for the data export.
 *
 * <p>Where it sits: SecurityConfig needs a USER or ADMIN token; then <b>controller</b> →
 * {@link SubscriptionExportService}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.6 and 7.9.
 */
// @RestController: the return value is written as JSON.
@RestController
public class SubscriptionExportController {

    private final SubscriptionExportService subscriptionExportService;

    /** @param subscriptionExportService builds the export */
    public SubscriptionExportController(SubscriptionExportService subscriptionExportService) {
        this.subscriptionExportService = subscriptionExportService;
    }

    /**
     * @param user the caller (from the token)
     * @return 200 {@code {"subscriptions","invoices","sessions"}}
     */
    // @GetMapping: handles GET. @AuthenticationPrincipal: the CurrentUser built from the token.
    @GetMapping("/api/v1/me/export")
    public SubscriptionExportResponse export(@AuthenticationPrincipal CurrentUser user) {
        return subscriptionExportService.exportFor(user);
    }
}
