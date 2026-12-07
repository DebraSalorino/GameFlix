package com.gameflix.subscription;

import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.CheckoutResponse;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
import com.gameflix.subscription.dto.PlanResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Plans, checkout, the simulated payment, and the current subscription.
 *
 * <p>Where it sits: {@link SubscriptionController} → <b>SubscriptionService</b> →
 * {@link PlanRepository}, {@link RegionCurrencyRepository}, {@link SubscriptionRepository} →
 * database.
 *
 * <p>Satisfies docs/SPEC.md section 7 (plans by region, checkout with the withdrawal
 * acknowledgement, payment confirmation, current subscription; M-04) and section 11, rule E-5
 * (payment confirmation is the single method {@link #confirmPayment}, which a Stripe webhook
 * could call later).
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class SubscriptionService {

    // The currency shown when no region is known (no token, or a region without a row).
    private static final String DEFAULT_CURRENCY = "USD";

    // The version of the acknowledgement wording the user agreed to (docs/SPEC.md section 7).
    static final String POLICY_VERSION = "2026-12";

    private final PlanRepository planRepository;
    private final RegionCurrencyRepository regionCurrencyRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final Clock clock;
    private final InvoiceRepository invoiceRepository;
    private final EntitlementService entitlementService;

    /**
     * @param planRepository           reads plans
     * @param regionCurrencyRepository maps a region to its currency
     * @param subscriptionRepository   reads and writes subscriptions
     * @param clock                    tells the time; tests pass a fixed clock
     * @param invoiceRepository        writes and lists invoices (run 15)
     * @param entitlementService       the one place that decides access (rule E-3), for {@code hasAccess}
     */
    public SubscriptionService(PlanRepository planRepository,
                               RegionCurrencyRepository regionCurrencyRepository,
                               SubscriptionRepository subscriptionRepository,
                               Clock clock,
                               InvoiceRepository invoiceRepository,
                               EntitlementService entitlementService) {
        this.planRepository = planRepository;
        this.regionCurrencyRepository = regionCurrencyRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.clock = clock;
        this.invoiceRepository = invoiceRepository;
        this.entitlementService = entitlementService;
    }

    /**
     * All plans with prices in the caller's currency.
     *
     * @param user the caller, or null when no token was sent
     * @return the three plans, cheapest first
     */
    public List<PlanResponse> listPlans(CurrentUser user) {
        // Without a token there is no region, so prices are shown in USD.
        String currency = DEFAULT_CURRENCY;
        if (user != null) {
            currency = currencyFor(user.region());
        }

        // Same numbers in every currency: there is no conversion (docs/SPEC.md section 7).
        List<PlanResponse> plans = new ArrayList<>();
        for (Plan plan : planRepository.findAllByOrderByTierRankAsc()) {
            plans.add(new PlanResponse(plan.getId(), plan.getName(), plan.getTierRank(),
                    plan.getMonthlyPrice(), plan.getAnnualPrice(), currency, plan.getConcurrentSessions()));
        }
        return plans;
    }

    /**
     * Starts a checkout: creates a PENDING subscription that becomes ACTIVE only after payment.
     *
     * @param user    the caller
     * @param request the validated plan id and interval, and the acknowledgement flag
     * @return the new subscription's id and the frontend URL of the simulated payment page
     * @throws ApiException 400 if the acknowledgement was not given; 404 if the plan does not
     *                      exist; 409 if the user already has an active subscription
     */
    public CheckoutResponse checkout(CurrentUser user, CheckoutRequest request) {
        Instant now = clock.instant();

        // The user must tick the box that gives up the 14-day right of withdrawal.
        // Boolean.TRUE.equals(...) is false for both false and a missing (null) value.
        if (!Boolean.TRUE.equals(request.withdrawalAcknowledged())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You must accept the withdrawal acknowledgement");
        }

        // The plan must exist.
        Optional<Plan> foundPlan = planRepository.findById(request.planId());
        if (foundPlan.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Plan not found");
        }

        // One current subscription per user (ACTIVE, GRACE, PAST_DUE, or CANCELED until its end);
        // after it has ended a new checkout works again (docs/SPEC-R2.md section 7.2).
        if (findCurrent(user.userId(), now).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "You already have a subscription");
        }

        // An older, unpaid checkout of the same user is thrown away first, so at most one PENDING
        // subscription exists per user.
        List<Subscription> olderPending = subscriptionRepository.findByUserIdAndStatus(user.userId(), SubscriptionStatus.PENDING);
        subscriptionRepository.deleteAll(olderPending);

        // Store when the acknowledgement was given and which wording it was.
        Subscription subscription = new Subscription(user.userId(), foundPlan.get(), request.interval(),
                currencyFor(user.region()), now, POLICY_VERSION, now);
        Subscription saved = subscriptionRepository.save(subscription);

        return new CheckoutResponse(saved.getId(), SubscriptionStatus.PENDING.name(),
                "/checkout/" + saved.getId() + "/pay");
    }

    /**
     * Checks that a subscription exists and belongs to the caller. The controller calls this
     * before {@link #confirmPayment}, which itself knows nothing about users (rule E-5).
     *
     * @param subscriptionId the subscription's id
     * @param user           the caller
     * @throws ApiException 404 if there is no such subscription; 403 if it belongs to someone else
     */
    public void requireOwner(Long subscriptionId, CurrentUser user) {
        Subscription subscription = findSubscription(subscriptionId);
        // SECURITY: owner only; nobody may pay for or decline someone else's checkout.
        if (!subscription.getUserId().equals(user.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This subscription belongs to another user");
        }
    }

    /**
     * Records the payment result for a PENDING subscription. Rule E-5: the simulated payment page
     * calls this today; a Stripe webhook controller would call the same method later.
     *
     * @param subscriptionId the subscription's id
     * @param outcome        PAID or DECLINED
     * @return PAID: the id and status ACTIVE; DECLINED: status DECLINED only
     * @throws ApiException 404 if there is no such subscription; 409 if it is not PENDING
     */
    // @Transactional: the lock, the activation and the invoice happen together or not at all.
    @Transactional
    public PaymentConfirmationResponse confirmPayment(Long subscriptionId, PaymentOutcome outcome) {
        // Lock the row first: a second "Pay" for the same checkout waits here, then finds the
        // subscription no longer PENDING and gets 409, so one payment writes one invoice
        // (run 15 review).
        subscriptionRepository.findWithLockById(subscriptionId);
        Subscription subscription = findSubscription(subscriptionId);

        // Only a PENDING subscription can be paid or declined; paying twice is refused.
        if (subscription.getStatus() != SubscriptionStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "This subscription is not waiting for payment");
        }

        // DECLINED: the unpaid checkout is removed, as if it never happened.
        if (outcome == PaymentOutcome.DECLINED) {
            subscriptionRepository.delete(subscription);
            return new PaymentConfirmationResponse(null, "DECLINED");
        }

        // PAID: active for one calendar month or one year from now. ZonedDateTime in UTC is used
        // because "one month" has no fixed number of seconds; Instant cannot add months.
        ZonedDateTime nowUtc = ZonedDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        ZonedDateTime periodEnd = nowUtc.plusMonths(1);
        if (subscription.getBillingInterval() == BillingInterval.ANNUAL) {
            periodEnd = nowUtc.plusYears(1);
        }
        subscription.activate(periodEnd.toInstant());
        subscriptionRepository.save(subscription);

        // The first payment is recorded as an INITIAL invoice: the plan's price for the chosen
        // interval, in the subscription's currency (docs/SPEC-R2.md section 7.1).
        BigDecimal amount = subscription.getPlan().getMonthlyPrice();
        if (subscription.getBillingInterval() == BillingInterval.ANNUAL) {
            amount = subscription.getPlan().getAnnualPrice();
        }
        invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.INITIAL, amount,
                subscription.getCurrencyCode(), Invoice.Outcome.PAID, clock.instant()));

        return new PaymentConfirmationResponse(subscription.getId(), subscription.getStatus().name());
    }

    /**
     * The caller's current subscription (ACTIVE, GRACE, PAST_DUE, or CANCELED before its end;
     * docs/SPEC-R2.md section 7.2).
     *
     * @param user the caller
     * @return its details, including whether it gives access now
     * @throws ApiException 404 "No active subscription"
     */
    public CurrentSubscriptionResponse getCurrentSubscription(CurrentUser user) {
        Optional<Subscription> current = findCurrent(user.userId(), clock.instant());
        if (current.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No active subscription");
        }
        return toCurrentResponse(current.get());
    }

    /**
     * Cancels the current subscription at the end of its period (docs/SPEC-R2.md section 7.3;
     * REQ-SUB-009, 029 to 031): it becomes CANCELED, access continues until {@code periodEnd}, and
     * nothing is refunded or invoiced.
     *
     * @param user the caller
     * @return the canceled subscription, as {@code GET /current} shows it
     * @throws ApiException 409 "Only an active subscription can be canceled"
     */
    public CurrentSubscriptionResponse cancel(CurrentUser user) {
        Instant now = clock.instant();
        Optional<Subscription> current = findCurrent(user.userId(), now);
        // Only ACTIVE can be canceled: GRACE and PAST_DUE are payment problems, CANCELED is done.
        if (current.isEmpty() || current.get().getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "Only an active subscription can be canceled");
        }
        Subscription subscription = current.get();
        subscription.cancel(now);
        subscriptionRepository.save(subscription);
        return toCurrentResponse(subscription);
    }

    /**
     * The caller's invoices for the billing history (docs/SPEC-R2.md section 7.2).
     *
     * @param user the caller
     * @return the invoices, newest first
     */
    public List<InvoiceResponse> listInvoices(CurrentUser user) {
        List<InvoiceResponse> result = new ArrayList<>();
        for (Invoice invoice : invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(user.userId())) {
            result.add(new InvoiceResponse(invoice.getId(), invoice.getKind().name(), invoice.getAmount(),
                    invoice.getCurrencyCode(), invoice.getOutcome().name(), invoice.getCreatedAt()));
        }
        return result;
    }

    /**
     * Builds the answer of {@code GET /current} (docs/SPEC-R2.md section 7.2).
     *
     * @param subscription a current subscription
     * @return its fields, whether it gives access now, and the cancel and grace dates
     */
    private CurrentSubscriptionResponse toCurrentResponse(Subscription subscription) {
        Plan plan = subscription.getPlan();
        // hasAccess comes from the one access rule (E-3), not from a second copy of it.
        boolean hasAccess = entitlementService.grantsAccess(subscription, clock.instant());
        Instant graceEndsAt = null;
        if (subscription.getGraceStartedAt() != null) {
            graceEndsAt = subscription.getGraceStartedAt().plus(EntitlementService.GRACE_PERIOD);
        }
        // A pending plan change comes with run 17; until then there is none.
        return new CurrentSubscriptionResponse(subscription.getId(), plan.getName(), plan.getTierRank(),
                subscription.getStatus().name(), subscription.getBillingInterval().name(),
                subscription.getCurrencyCode(), subscription.getPeriodEnd(), plan.getConcurrentSessions(),
                hasAccess, subscription.getCanceledAt(), graceEndsAt, subscription.getPaymentMethodStatus(), null);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The user's current subscription (docs/SPEC-R2.md section 7.2): the newest one that is ACTIVE,
     * GRACE or PAST_DUE, or CANCELED with its period end still ahead.
     *
     * @param userId the user's id
     * @param now    the current moment
     * @return the subscription, or empty when the user has none
     */
    private Optional<Subscription> findCurrent(Long userId, Instant now) {
        Optional<Subscription> newest =
                subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(userId, EntitlementService.CURRENT_STATUSES);
        if (newest.isEmpty()) {
            return Optional.empty();
        }
        Subscription subscription = newest.get();
        // A canceled subscription stops being current when its paid period ends.
        if (subscription.getStatus() == SubscriptionStatus.CANCELED) {
            Instant periodEnd = subscription.getPeriodEnd();
            if (periodEnd == null || !periodEnd.isAfter(now)) {
                return Optional.empty();
            }
        }
        return newest;
    }

    /**
     * @param subscriptionId the subscription's id
     * @return the subscription
     * @throws ApiException 404 if there is no such subscription
     */
    private Subscription findSubscription(Long subscriptionId) {
        Optional<Subscription> found = subscriptionRepository.findById(subscriptionId);
        if (found.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Subscription not found");
        }
        return found.get();
    }

    /**
     * @param region "US", "EU", "UK" or null
     * @return the region's currency, or USD if the region is unknown or missing
     */
    private String currencyFor(String region) {
        if (region == null) {
            return DEFAULT_CURRENCY;
        }
        Optional<RegionCurrency> found = regionCurrencyRepository.findById(region);
        if (found.isEmpty()) {
            return DEFAULT_CURRENCY;
        }
        return found.get().getCurrencyCode();
    }
}
