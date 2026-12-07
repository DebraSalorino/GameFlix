package com.gameflix.subscription;

import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.CheckoutResponse;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.PaymentRecoveryRequest;
import com.gameflix.subscription.dto.PendingChangeRequest;
import com.gameflix.subscription.dto.PendingChangeResponse;
import com.gameflix.subscription.dto.PaymentConfirmationRequest;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
import com.gameflix.subscription.dto.PlanResponse;
import com.gameflix.subscription.dto.SimulatedPaymentMethodRequest;
import com.gameflix.subscription.dto.UpgradeQuoteResponse;
import com.gameflix.subscription.dto.UpgradeRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * The plan and subscription endpoints under {@code /api/v1}.
 *
 * <p>Where it sits: Spring Security has already checked the token ({@link SecurityConfig}) and
 * turned it into a {@link CurrentUser}; then <b>controller</b> → {@link SubscriptionService} →
 * repositories → database. Errors become JSON in {@link GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC.md section 7, "Endpoints" (plans, checkout, payment confirmation,
 * current subscription; M-04) and rule E-5 (the payment confirmation endpoint is a thin caller of
 * {@link SubscriptionService#confirmPayment}).
 */
// @RestController: return values are written as JSON. @RequestMapping: paths start with /api/v1.
@RestController
@RequestMapping("/api/v1")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    /** @param subscriptionService the plan and subscription rules */
    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    /**
     * The three plans with prices in the caller's currency (public).
     *
     * @param user the caller, or null when no token was sent
     * @return 200 with the plans
     */
    // @AuthenticationPrincipal: hands us the CurrentUser that SecurityConfig built from the token,
    // or null when the request has no token (this path is public).
    @GetMapping("/plans")
    public List<PlanResponse> listPlans(@AuthenticationPrincipal CurrentUser user) {
        return subscriptionService.listPlans(user);
    }

    /**
     * Starts a checkout (needs a token).
     *
     * @param user    the caller
     * @param request the plan, interval and acknowledgement
     * @return 201 with the PENDING subscription and the payment page URL; 400, 404 or 409 on error
     */
    // @Valid @RequestBody: build the record from the JSON body and check its rules (failure → 400).
    @PostMapping("/subscriptions/checkout")
    public ResponseEntity<CheckoutResponse> checkout(@AuthenticationPrincipal CurrentUser user,
                                                     @Valid @RequestBody CheckoutRequest request) {
        CheckoutResponse response = subscriptionService.checkout(user, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Records the simulated payment's result (needs a token; owner only). Stands in for the
     * Stripe webhook (D-02).
     *
     * @param user           the caller
     * @param subscriptionId the id from the path
     * @param request        PAID or DECLINED
     * @return 200 with the new status; 403 if not the owner; 404 if missing; 409 if not PENDING
     */
    // @PathVariable: take subscriptionId from the {subscriptionId} part of the path.
    @PostMapping("/subscriptions/{subscriptionId}/payment-confirmation")
    public PaymentConfirmationResponse confirmPayment(@AuthenticationPrincipal CurrentUser user,
                                                      @PathVariable Long subscriptionId,
                                                      @Valid @RequestBody PaymentConfirmationRequest request) {
        // SECURITY: check ownership here; confirmPayment itself is user-agnostic (rule E-5).
        subscriptionService.requireOwner(subscriptionId, user);
        return subscriptionService.confirmPayment(subscriptionId, request.outcome());
    }

    /**
     * The caller's current subscription (needs a token; docs/SPEC-R2.md section 7.2).
     *
     * @param user the caller
     * @return 200 with the subscription; 404 {@code {"message":"No active subscription"}}
     */
    @GetMapping("/subscriptions/current")
    public CurrentSubscriptionResponse getCurrentSubscription(@AuthenticationPrincipal CurrentUser user) {
        return subscriptionService.getCurrentSubscription(user);
    }

    /**
     * Cancels the current subscription at the end of its period (docs/SPEC-R2.md section 7.3).
     *
     * @param user the caller
     * @return 200 the canceled subscription; 409 {@code {"message":"Only an active subscription can be canceled"}}
     */
    @PostMapping("/subscriptions/current/cancel")
    public CurrentSubscriptionResponse cancel(@AuthenticationPrincipal CurrentUser user) {
        return subscriptionService.cancel(user);
    }

    /**
     * Switches the simulated payment method (docs/SPEC-R2.md section 7.4; D-68).
     *
     * @param user    the caller
     * @param request {@code {"status":"OK"|"FAILING"}}
     * @return 200 the subscription; 400 for another status; 404 without a current subscription
     */
    // @PutMapping: handles PUT. @RequestBody: the JSON body becomes the record.
    @PutMapping("/subscriptions/current/simulated-payment-method")
    public CurrentSubscriptionResponse setSimulatedPaymentMethod(@AuthenticationPrincipal CurrentUser user,
                                                                 @RequestBody SimulatedPaymentMethodRequest request) {
        return subscriptionService.setSimulatedPaymentMethod(user, request.status());
    }

    /**
     * Pays an overdue renewal (simulated) from GRACE or PAST_DUE (docs/SPEC-R2.md section 7.4).
     *
     * @param user    the caller
     * @param request {@code {"outcome":"PAID"|"DECLINED"}}
     * @return 200 the subscription; 409 {@code {"message":"This subscription has no payment to recover"}}
     */
    @PostMapping("/subscriptions/current/payment-recovery")
    public CurrentSubscriptionResponse recoverPayment(@AuthenticationPrincipal CurrentUser user,
                                                      @Valid @RequestBody PaymentRecoveryRequest request) {
        return subscriptionService.recoverPayment(user, request.outcome());
    }

    /**
     * What an upgrade costs now (docs/SPEC-R2.md section 7.5).
     *
     * @param user   the caller
     * @param planId the higher plan (query parameter)
     * @return 200 {@code {"planId","planName","proratedAmount","currency"}}; 400; 404; 409
     */
    // @RequestParam: takes ?planId= from the URL.
    @GetMapping("/subscriptions/current/upgrade-quote")
    public UpgradeQuoteResponse upgradeQuote(@AuthenticationPrincipal CurrentUser user, @RequestParam Long planId) {
        return subscriptionService.upgradeQuote(user, planId);
    }

    /**
     * Upgrades now with a simulated payment (docs/SPEC-R2.md section 7.5).
     *
     * @param user    the caller
     * @param request {@code {"planId","outcome"}}
     * @return 200 the subscription (PAID) or {@code {"status":"DECLINED","message":...}}; 400; 404; 409
     */
    @PostMapping("/subscriptions/current/upgrade")
    public Object upgrade(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody UpgradeRequest request) {
        return subscriptionService.upgrade(user, request.planId(), request.outcome());
    }

    /**
     * Schedules a downgrade for the end of the period (docs/SPEC-R2.md section 7.5).
     *
     * @param user    the caller
     * @param request {@code {"planId"}}
     * @return 200 {@code {"planName","effectiveAt"}}; 400; 404; 409
     */
    @PutMapping("/subscriptions/current/pending-change")
    public PendingChangeResponse schedulePendingChange(@AuthenticationPrincipal CurrentUser user,
                                                       @Valid @RequestBody PendingChangeRequest request) {
        return subscriptionService.schedulePendingChange(user, request.planId());
    }

    /**
     * Removes a scheduled downgrade ("Keep my current plan").
     *
     * @param user the caller
     * @return 204; 404 {@code {"message":"No pending plan change"}}
     */
    // @DeleteMapping: handles DELETE.
    @DeleteMapping("/subscriptions/current/pending-change")
    public ResponseEntity<Void> cancelPendingChange(@AuthenticationPrincipal CurrentUser user) {
        subscriptionService.cancelPendingChange(user);
        return ResponseEntity.noContent().build();
    }

    /**
     * The caller's invoices, newest first (docs/SPEC-R2.md section 7.2).
     *
     * @param user the caller
     * @return 200 the invoices
     */
    @GetMapping("/subscriptions/invoices")
    public List<InvoiceResponse> listInvoices(@AuthenticationPrincipal CurrentUser user) {
        return subscriptionService.listInvoices(user);
    }
}
