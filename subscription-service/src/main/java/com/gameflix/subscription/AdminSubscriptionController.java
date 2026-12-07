package com.gameflix.subscription;

import com.gameflix.subscription.dto.AdminSubscriptionView;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.ErrorResponse;
import com.gameflix.subscription.dto.OverrideRequest;
import com.gameflix.subscription.dto.OverrideResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The administrator's subscription endpoints under {@code /api/v1/admin}.
 *
 * <p>Where it sits: {@link SecurityConfig} lets only ADMIN tokens through (rule E-7); then
 * <b>controller</b> → {@link AdminSubscriptionService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 7.9.
 */
// @RestController: the methods' return values become JSON. @RequestMapping: the common path.
@RestController
@RequestMapping("/api/v1/admin")
public class AdminSubscriptionController {

    private final AdminSubscriptionService adminSubscriptionService;

    /** @param adminSubscriptionService the administrator's subscription rules */
    public AdminSubscriptionController(AdminSubscriptionService adminSubscriptionService) {
        this.adminSubscriptionService = adminSubscriptionService;
    }

    /**
     * @param userId the account (from the path)
     * @return 200 subscription (or null), invoices, active sessions, overrides
     */
    // @GetMapping: handles GET. @PathVariable: takes {userId} from the URL.
    @GetMapping("/accounts/{userId}/subscription")
    public AdminSubscriptionView getAccountView(@PathVariable Long userId) {
        return adminSubscriptionService.getAccountView(userId);
    }

    /**
     * No price, payment outcome or billing date can be changed (REQ-ADM-023): the endpoint exists
     * only to say so.
     *
     * @param userId the account (unused)
     * @return 405 with the reason
     */
    // @PutMapping: handles PUT. SECURITY: it exists only to refuse; nothing is read or changed.
    @PutMapping("/accounts/{userId}/subscription")
    public ResponseEntity<ErrorResponse> editSubscription(@PathVariable Long userId) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(new ErrorResponse(
                "Subscriptions cannot be edited. No price, payment outcome or billing date can be changed."));
    }

    /**
     * @param admin  the administrator (from the token)
     * @param userId the account
     * @return 200 the canceled subscription; 409 when it is not ACTIVE
     */
    // @PostMapping: handles POST. @AuthenticationPrincipal: the CurrentUser that SecurityConfig
    // built from the token.
    @PostMapping("/accounts/{userId}/subscription/cancel")
    public CurrentSubscriptionResponse cancel(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long userId) {
        return adminSubscriptionService.cancel(admin, userId);
    }

    /**
     * @param admin   the administrator
     * @param request user, game, reason (5 to 200 characters) and a future expiry
     * @return 201 the override; 400
     */
    // @Valid @RequestBody: read the JSON body and check its rules (OverrideRequest).
    @PostMapping("/overrides")
    public ResponseEntity<OverrideResponse> createOverride(@AuthenticationPrincipal CurrentUser admin,
                                                           @Valid @RequestBody OverrideRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminSubscriptionService.createOverride(admin, request));
    }

    /**
     * @param userId the user
     * @return 200 that user's overrides, newest first
     */
    // @RequestParam: the userId query parameter, required (a missing one is 400).
    @GetMapping("/overrides")
    public List<OverrideResponse> listOverrides(@RequestParam Long userId) {
        return adminSubscriptionService.listOverrides(userId);
    }
}
