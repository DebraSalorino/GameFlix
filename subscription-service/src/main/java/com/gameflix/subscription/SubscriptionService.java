package com.gameflix.subscription;

import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.CheckoutResponse;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
import com.gameflix.subscription.dto.PlanResponse;
import com.gameflix.subscription.dto.PendingChangeResponse;
import com.gameflix.subscription.dto.UpgradeDeclinedResponse;
import com.gameflix.subscription.dto.UpgradeQuoteResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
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

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);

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
    private final PendingPlanChangeRepository pendingPlanChangeRepository;

    /**
     * @param planRepository           reads plans
     * @param regionCurrencyRepository maps a region to its currency
     * @param subscriptionRepository   reads and writes subscriptions
     * @param clock                    tells the time; tests pass a fixed clock
     * @param invoiceRepository        writes and lists invoices (run 15)
     * @param entitlementService       the one place that decides access (rule E-3), for {@code hasAccess}
     * @param pendingPlanChangeRepository downgrades scheduled for the period end (run 17)
     */
    public SubscriptionService(PlanRepository planRepository,
                               RegionCurrencyRepository regionCurrencyRepository,
                               SubscriptionRepository subscriptionRepository,
                               Clock clock,
                               InvoiceRepository invoiceRepository,
                               EntitlementService entitlementService,
                               PendingPlanChangeRepository pendingPlanChangeRepository) {
        this.planRepository = planRepository;
        this.regionCurrencyRepository = regionCurrencyRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.clock = clock;
        this.invoiceRepository = invoiceRepository;
        this.entitlementService = entitlementService;
        this.pendingPlanChangeRepository = pendingPlanChangeRepository;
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
        subscription.activate(plusOneInterval(clock.instant(), subscription.getBillingInterval()));
        subscriptionRepository.save(subscription);

        // The first payment is recorded as an INITIAL invoice: the plan's price for the chosen
        // interval, in the subscription's currency (docs/SPEC-R2.md section 7.1).
        invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.INITIAL,
                priceFor(subscription), subscription.getCurrencyCode(), Invoice.Outcome.PAID, clock.instant()));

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
    // @Transactional: read and change in one transaction; a parallel change (for example the
    // lifecycle job) makes the commit fail instead of being overwritten (run 16 review).
    @Transactional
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
        // A canceled plan does not renew, so a scheduled downgrade no longer applies (SPEC-R2 7.3).
        removePendingChange(subscription);
        return toCurrentResponse(subscription);
    }

    /**
     * Whether a user has a subscription that would renew (and be charged) at its period end: an
     * ACTIVE one. Auth asks before anonymizing a deleted account (run 24 review): an old access
     * token can still subscribe for a few minutes after the deletion request.
     *
     * @param userId the user
     * @return true when an ACTIVE subscription exists
     */
    public boolean hasRenewingSubscription(Long userId) {
        return !subscriptionRepository.findByUserIdAndStatus(userId, SubscriptionStatus.ACTIVE).isEmpty();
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
     * The lifecycle rules, run by {@link LifecycleJob} (docs/SPEC-R2.md section 7.4): (1) a
     * CANCELED subscription whose period has ended becomes EXPIRED; (2) an ACTIVE one whose period
     * has ended is renewed: with a working (simulated) payment method a RENEWAL invoice PAID and
     * one more interval, with a failing one a RENEWAL invoice FAILED and 7 days of GRACE; (3) a
     * GRACE period that started 7 or more days ago ends: PAST_DUE.
     *
     * @param now the moment to judge against (the job passes {@code clock.instant()})
     */
    public void processDue(Instant now) {
        // Step 1: canceled and over.
        for (Subscription subscription : subscriptionRepository.findByStatusAndPeriodEndBefore(
                SubscriptionStatus.CANCELED, now)) {
            processOne(subscription, now, "expire");
        }
        // Step 2: active and due for renewal.
        for (Subscription subscription : subscriptionRepository.findByStatusAndPeriodEndBefore(
                SubscriptionStatus.ACTIVE, now)) {
            processOne(subscription, now, "renew");
        }
        // Step 3: grace started at least 7 days ago.
        for (Subscription subscription : subscriptionRepository.findByStatusAndGraceStartedAtLessThanEqual(
                SubscriptionStatus.GRACE, now.minus(EntitlementService.GRACE_PERIOD))) {
            processOne(subscription, now, "pastDue");
        }
    }

    /**
     * Applies one lifecycle step to one subscription. A failure here is logged and does not stop
     * the other subscriptions (docs/SPEC-R2.md section 3.6).
     *
     * @param subscription the subscription
     * @param now          the current moment
     * @param step         "expire", "renew" or "pastDue"
     */
    private void processOne(Subscription subscription, Instant now, String step) {
        try {
            if ("expire".equals(step)) {
                subscription.expire();
                subscriptionRepository.save(subscription);
            } else if ("renew".equals(step)) {
                renewOrStartGrace(subscription, now);
            } else {
                subscription.markPastDue();
                subscriptionRepository.save(subscription);
            }
        } catch (RuntimeException failure) {
            // A user changed this subscription since it was read (@Version) or something else
            // failed: nothing is lost, the next run reads it again.
            // Only the kind of failure and the id: no user data in the log.
            log.error("Lifecycle step {} failed for subscription {}: {}", step, subscription.getId(),
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * Step 2 for one subscription: charge the (simulated) payment method for the next interval.
     *
     * @param subscription an ACTIVE subscription whose period has ended
     * @param now          the current moment
     */
    private void renewOrStartGrace(Subscription subscription, Instant now) {
        // A downgrade scheduled for this moment happens first, so the renewal is charged at the
        // new plan's price (docs/SPEC-R2.md sections 7.4 and 7.5).
        Optional<PendingPlanChange> pending = pendingPlanChangeRepository.findById(subscription.getId());
        if (pending.isPresent()) {
            subscription.changePlan(pending.get().getNewPlan());
        }
        boolean paymentWorks = "OK".equals(subscription.getPaymentMethodStatus());
        Invoice.Outcome outcome = Invoice.Outcome.FAILED;
        if (paymentWorks) {
            outcome = Invoice.Outcome.PAID;
        }
        if (paymentWorks) {
            // Paid: one more interval, counted from the old end so the billing date stays.
            subscription.renew(plusOneInterval(subscription.getPeriodEnd(), subscription.getBillingInterval()));
        } else {
            // Failed: 7 days of grace with access (REQ-SUB-021).
            subscription.startGrace(now);
        }
        // The subscription is saved first: if a user changed it meanwhile, @Version refuses this
        // save and no invoice is written (run 16 review). Then the charge is recorded.
        subscriptionRepository.save(subscription);
        // Only now that the new plan is saved is the scheduled downgrade done; if the save above
        // was refused, the row stays and the next run applies it (run 17 review).
        if (pending.isPresent()) {
            pendingPlanChangeRepository.delete(pending.get());
        }
        invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.RENEWAL,
                priceFor(subscription), subscription.getCurrencyCode(), outcome, now));
    }

    /**
     * Pays an overdue renewal (simulated) from GRACE or PAST_DUE (docs/SPEC-R2.md section 7.4;
     * REQ-SUB-023, 028). PAID: a RENEWAL invoice PAID, ACTIVE again, payment method OK, and the
     * period end one interval after the old one (or after now, if that would still be past).
     * DECLINED: a RENEWAL invoice FAILED, nothing else changes.
     *
     * @param user    the caller
     * @param outcome PAID or DECLINED
     * @return the subscription afterwards
     * @throws ApiException 409 "This subscription has no payment to recover"
     */
    // @Transactional: the invoice and the status change commit together. Two "Pay" clicks at the
    // same moment both read the same version; the second commit fails on @Version and rolls back
    // its invoice too, so one overdue period is charged once (run 16 review).
    @Transactional
    public CurrentSubscriptionResponse recoverPayment(CurrentUser user, PaymentOutcome outcome) {
        Instant now = clock.instant();
        Optional<Subscription> current = findCurrent(user.userId(), now);
        // Only GRACE and PAST_DUE owe a payment.
        if (current.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "This subscription has no payment to recover");
        }
        Subscription subscription = current.get();
        SubscriptionStatus status = subscription.getStatus();
        if (status != SubscriptionStatus.GRACE && status != SubscriptionStatus.PAST_DUE) {
            throw new ApiException(HttpStatus.CONFLICT, "This subscription has no payment to recover");
        }

        if (outcome == PaymentOutcome.DECLINED) {
            invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.RENEWAL,
                    priceFor(subscription), subscription.getCurrencyCode(), Invoice.Outcome.FAILED, now));
            return toCurrentResponse(subscription);
        }

        // PAID: keep the billing date if it is still ahead after one interval; otherwise start a
        // fresh interval from now, so the user never pays for time already gone.
        Instant newEnd = plusOneInterval(subscription.getPeriodEnd(), subscription.getBillingInterval());
        if (!newEnd.isAfter(now)) {
            newEnd = plusOneInterval(now, subscription.getBillingInterval());
        }
        invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.RENEWAL,
                priceFor(subscription), subscription.getCurrencyCode(), Invoice.Outcome.PAID, now));
        subscription.recover(newEnd);
        subscriptionRepository.save(subscription);
        return toCurrentResponse(subscription);
    }

    /**
     * Switches the current subscription's simulated payment method (docs/SPEC-R2.md section 7.4;
     * D-68): "FAILING" makes the next renewal fail.
     *
     * @param user   the caller
     * @param status "OK" or "FAILING"
     * @return the subscription afterwards
     * @throws ApiException 400 "Choose OK or FAILING"; 404 "No active subscription"
     */
    @Transactional
    public CurrentSubscriptionResponse setSimulatedPaymentMethod(CurrentUser user, String status) {
        if (!"OK".equals(status) && !"FAILING".equals(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose OK or FAILING");
        }
        Optional<Subscription> current = findCurrent(user.userId(), clock.instant());
        if (current.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No active subscription");
        }
        Subscription subscription = current.get();
        subscription.setPaymentMethodStatus(status);
        subscriptionRepository.save(subscription);
        return toCurrentResponse(subscription);
    }

    /**
     * What an upgrade to a higher plan costs now (docs/SPEC-R2.md section 7.5; REQ-SUB-034).
     *
     * @param user   the caller
     * @param planId the higher plan
     * @return the plan, the prorated amount and the currency
     * @throws ApiException 404 unknown plan; 409 not ACTIVE; 400 not a higher plan
     */
    public UpgradeQuoteResponse upgradeQuote(CurrentUser user, Long planId) {
        Instant now = clock.instant();
        Plan newPlan = findPlan(planId);
        Subscription subscription = requireActive(user, now);
        requireHigher(subscription, newPlan);
        BigDecimal amount = prorate(priceFor(subscription), priceOf(newPlan, subscription.getBillingInterval()), now,
                subscription.getPeriodEnd(), subscription.getBillingInterval());
        return new UpgradeQuoteResponse(newPlan.getId(), newPlan.getName(), amount, subscription.getCurrencyCode());
    }

    /**
     * Upgrades now (docs/SPEC-R2.md section 7.5; REQ-SUB-034, 035). PAID: an UPGRADE invoice PAID
     * for the prorated amount, the new plan from this moment, the same period end, and any
     * scheduled downgrade removed. DECLINED: an UPGRADE invoice FAILED and nothing else changes.
     *
     * @param user    the caller
     * @param planId  the higher plan
     * @param outcome PAID or DECLINED (simulated)
     * @return the subscription afterwards (PAID), or an {@link UpgradeDeclinedResponse}
     * @throws ApiException 404 unknown plan; 409 not ACTIVE; 400 not a higher plan
     */
    // @Transactional: the invoice and the plan change commit together (and @Version on
    // Subscription refuses a parallel change; run 16).
    @Transactional
    public Object upgrade(CurrentUser user, Long planId, PaymentOutcome outcome) {
        Instant now = clock.instant();
        Plan newPlan = findPlan(planId);
        Subscription subscription = requireActive(user, now);
        requireHigher(subscription, newPlan);
        BigDecimal amount = prorate(priceFor(subscription), priceOf(newPlan, subscription.getBillingInterval()), now,
                subscription.getPeriodEnd(), subscription.getBillingInterval());

        if (outcome == PaymentOutcome.DECLINED) {
            invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.UPGRADE, amount,
                    subscription.getCurrencyCode(), Invoice.Outcome.FAILED, now));
            return new UpgradeDeclinedResponse("DECLINED", "Your upgrade was not completed. Your plan has not changed.");
        }

        invoiceRepository.save(new Invoice(subscription, subscription.getUserId(), Invoice.Kind.UPGRADE, amount,
                subscription.getCurrencyCode(), Invoice.Outcome.PAID, now));
        subscription.changePlan(newPlan);
        subscriptionRepository.save(subscription);
        // An upgrade replaces any scheduled downgrade (SPEC-R2 7.5).
        removePendingChange(subscription);
        return toCurrentResponse(subscription);
    }

    /**
     * Schedules a downgrade for the end of the period, replacing any earlier one
     * (docs/SPEC-R2.md section 7.5; REQ-SUB-036, 037).
     *
     * @param user   the caller
     * @param planId the lower plan
     * @return the plan and the moment it takes effect
     * @throws ApiException 404 unknown plan; 409 not ACTIVE; 400 not a lower plan
     */
    @Transactional
    public PendingChangeResponse schedulePendingChange(CurrentUser user, Long planId) {
        Instant now = clock.instant();
        Plan newPlan = findPlan(planId);
        Subscription subscription = requireActive(user, now);
        if (newPlan.getTierRank() >= subscription.getPlan().getTierRank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a lower plan to schedule a downgrade");
        }
        // The subscription's id is the row's key, so saving again replaces the earlier choice.
        pendingPlanChangeRepository.save(new PendingPlanChange(subscription.getId(), newPlan,
                subscription.getPeriodEnd(), now));
        return new PendingChangeResponse(newPlan.getName(), subscription.getPeriodEnd());
    }

    /**
     * "Keep my current plan": removes a scheduled downgrade (docs/SPEC-R2.md section 7.5).
     *
     * @param user the caller
     * @throws ApiException 404 "No pending plan change"
     */
    @Transactional
    public void cancelPendingChange(CurrentUser user) {
        Optional<Subscription> current = findCurrent(user.userId(), clock.instant());
        Optional<PendingPlanChange> pending = Optional.empty();
        if (current.isPresent()) {
            pending = pendingPlanChangeRepository.findById(current.get().getId());
        }
        if (pending.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No pending plan change");
        }
        pendingPlanChangeRepository.delete(pending.get());
    }

    /**
     * The prorated price of an upgrade (docs/SPEC-R2.md section 7.5): the price difference times
     * the share of the current period that is left, in seconds, rounded half-up to 2 decimals. The
     * current period starts one interval before {@code periodEnd}.
     * Example: 14.99 to 19.99 monthly, end Dec 31, now Dec 16: 5.00 x 15 days / 31 days = 2.42.
     *
     * @param oldPrice  the current plan's price for the interval
     * @param newPrice  the new plan's price for the interval
     * @param now       the current moment
     * @param periodEnd the end of the paid period
     * @param interval  MONTHLY or ANNUAL
     * @return the amount to pay now (0.00 once the period has ended)
     */
    static BigDecimal prorate(BigDecimal oldPrice, BigDecimal newPrice, Instant now, Instant periodEnd,
                              BillingInterval interval) {
        Instant periodStart = minusOneInterval(periodEnd, interval);
        long periodSeconds = Duration.between(periodStart, periodEnd).getSeconds();
        // Seconds left in the period; none once it has ended.
        long secondsLeft = Math.max(0, Duration.between(now, periodEnd).getSeconds());
        BigDecimal difference = newPrice.subtract(oldPrice);
        return difference.multiply(BigDecimal.valueOf(secondsLeft))
                .divide(BigDecimal.valueOf(periodSeconds), 2, RoundingMode.HALF_UP);
    }

    /**
     * @param user the caller
     * @param now  the current moment
     * @return the current subscription, which must be ACTIVE
     * @throws ApiException 409 "Only an active subscription can change plan"
     */
    private Subscription requireActive(CurrentUser user, Instant now) {
        Optional<Subscription> current = findCurrent(user.userId(), now);
        if (current.isEmpty() || current.get().getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "Only an active subscription can change plan");
        }
        return current.get();
    }

    /**
     * @param subscription the current subscription
     * @param newPlan      the plan asked for
     * @throws ApiException 400 "Choose a higher plan to upgrade" unless its tier is higher
     */
    private static void requireHigher(Subscription subscription, Plan newPlan) {
        if (newPlan.getTierRank() <= subscription.getPlan().getTierRank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a higher plan to upgrade");
        }
    }

    /**
     * @param planId a plan's id
     * @return the plan
     * @throws ApiException 404 "Plan not found"
     */
    private Plan findPlan(Long planId) {
        Optional<Plan> found = planRepository.findById(planId);
        if (found.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Plan not found");
        }
        return found.get();
    }

    /**
     * Removes the subscription's scheduled downgrade, if there is one.
     *
     * @param subscription the subscription
     */
    private void removePendingChange(Subscription subscription) {
        Optional<PendingPlanChange> pending = pendingPlanChangeRepository.findById(subscription.getId());
        if (pending.isPresent()) {
            pendingPlanChangeRepository.delete(pending.get());
        }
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
        // A downgrade scheduled for the period end, if any (run 17).
        PendingChangeResponse pendingChange = null;
        Optional<PendingPlanChange> pending = pendingPlanChangeRepository.findById(subscription.getId());
        if (pending.isPresent()) {
            pendingChange = new PendingChangeResponse(pending.get().getNewPlan().getName(), pending.get().getEffectiveAt());
        }
        return new CurrentSubscriptionResponse(subscription.getId(), plan.getName(), plan.getTierRank(),
                subscription.getStatus().name(), subscription.getBillingInterval().name(),
                subscription.getCurrencyCode(), subscription.getPeriodEnd(), plan.getConcurrentSessions(),
                hasAccess, subscription.getCanceledAt(), graceEndsAt, subscription.getPaymentMethodStatus(), pendingChange);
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
     * @param subscription a subscription
     * @return its plan's price for its billing interval (monthly or annual)
     */
    private BigDecimal priceFor(Subscription subscription) {
        return priceOf(subscription.getPlan(), subscription.getBillingInterval());
    }

    /**
     * @param plan     a plan
     * @param interval MONTHLY or ANNUAL
     * @return the plan's price for that interval
     */
    private static BigDecimal priceOf(Plan plan, BillingInterval interval) {
        if (interval == BillingInterval.ANNUAL) {
            return plan.getAnnualPrice();
        }
        return plan.getMonthlyPrice();
    }

    /**
     * One billing interval before a moment, in UTC (the start of the period that ends then).
     *
     * @param to       the end
     * @param interval MONTHLY or ANNUAL
     * @return the moment one interval earlier
     */
    private static Instant minusOneInterval(Instant to, BillingInterval interval) {
        ZonedDateTime toUtc = ZonedDateTime.ofInstant(to, ZoneOffset.UTC);
        if (interval == BillingInterval.ANNUAL) {
            return toUtc.minusYears(1).toInstant();
        }
        return toUtc.minusMonths(1).toInstant();
    }

    /**
     * One billing interval after a moment: one calendar month or one year, counted in UTC.
     * ZonedDateTime is used because "one month" has no fixed number of seconds.
     *
     * @param from     the start
     * @param interval MONTHLY or ANNUAL
     * @return the moment one interval later
     */
    private static Instant plusOneInterval(Instant from, BillingInterval interval) {
        ZonedDateTime fromUtc = ZonedDateTime.ofInstant(from, ZoneOffset.UTC);
        if (interval == BillingInterval.ANNUAL) {
            return fromUtc.plusYears(1).toInstant();
        }
        return fromUtc.plusMonths(1).toInstant();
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
