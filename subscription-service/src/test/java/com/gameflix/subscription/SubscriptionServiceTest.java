package com.gameflix.subscription;

import static org.junit.jupiter.api.Assertions.assertSame;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import java.util.Set;
import java.util.HashSet;
import java.util.Collection;
import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
import com.gameflix.subscription.dto.PendingChangeResponse;
import com.gameflix.subscription.dto.UpgradeDeclinedResponse;
import com.gameflix.subscription.dto.UpgradeQuoteResponse;
import org.mockito.Mockito;
import org.mockito.invocation.Invocation;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SubscriptionService} (docs/SPEC.md section 7, "Tests"; M-04, M-09):
 * checkout without the acknowledgement is refused; PAID activates and sets the period end;
 * DECLINED deletes; a second checkout while ACTIVE is 409. Run 15 (subscription states): the
 * INITIAL invoice, the richer current subscription, cancellation and the invoice list. Run 16
 * (renewal and grace): one test per transition of {@code processDue}, payment recovery and the
 * simulated payment method (docs/SPEC-R2.md section 7.4).
 *
 * <p>The repositories are Mockito mocks and the clock is fixed; no MySQL is needed.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private static final CurrentUser USER = new CurrentUser(42L, "USER", "EU");

    // The period end used by the run 15 examples (idea.md: period_end 2026-12-31).
    private static final Instant DEC_31 = Instant.parse("2026-12-31T00:00:00Z");

    @Mock
    private PlanRepository planRepository;

    @Mock
    private RegionCurrencyRepository regionCurrencyRepository;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private PendingPlanChangeRepository pendingPlanChangeRepository;

    private SubscriptionService subscriptionService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        // Run 15 fixture change: the constructor gains InvoiceRepository and EntitlementService,
        // last and in that order. The EntitlementService is real, so grantsAccess (rule E-3)
        // decides hasAccess; its Catalog client and session repository are never used here.
        // Run 19 fixture change: EntitlementService gains EntitlementOverrideRepository, last.
        EntitlementService entitlementService = new EntitlementService(mock(CatalogClient.class),
                subscriptionRepository, planRepository, mock(PlaySessionRepository.class), fixedClock, 180,
                mock(EntitlementOverrideRepository.class), mock(RegionCurrencyRepository.class));
        // Run 17 fixture change: the constructor gains PendingPlanChangeRepository, last.
        subscriptionService = new SubscriptionService(planRepository, regionCurrencyRepository,
                subscriptionRepository, fixedClock, invoiceRepository, entitlementService,
                pendingPlanChangeRepository);
    }

    /**
     * EDGE CASE. Rule: checkout needs the withdrawal acknowledgement.
     * Sends: checkout for plan 2, MONTHLY, withdrawalAcknowledged = false.
     * Expects: ApiException 400 "You must accept the withdrawal acknowledgement"; nothing saved.
     */
    @Test
    void checkoutWithoutAcknowledgement_isRefused() {
        CheckoutRequest request = new CheckoutRequest(2L, BillingInterval.MONTHLY, false);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.checkout(USER, request));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("You must accept the withdrawal acknowledgement", error.getMessage());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    /**
     * Rule: PAID turns a PENDING subscription ACTIVE, with the period ending one calendar month later.
     * Sends: confirmPayment(7, PAID) for a PENDING MONTHLY subscription.
     * Expects: status ACTIVE in the response and on the entity, period end 2027-01-08T12:00:00Z, saved.
     */
    @Test
    void paid_activates_andSetsPeriodEnd() {
        Subscription pending = pendingSubscription();
        when(subscriptionRepository.findById(7L)).thenReturn(Optional.of(pending));

        PaymentConfirmationResponse response = subscriptionService.confirmPayment(7L, PaymentOutcome.PAID);

        assertEquals("ACTIVE", response.status());
        assertEquals(SubscriptionStatus.ACTIVE, pending.getStatus());
        assertEquals(Instant.parse("2027-01-08T12:00:00Z"), pending.getPeriodEnd());
        verify(subscriptionRepository).save(pending);
    }

    /**
     * Rule: DECLINED deletes the PENDING subscription.
     * Sends: confirmPayment(7, DECLINED) for a PENDING subscription.
     * Expects: the row is deleted; the response is {"status":"DECLINED"} with no id.
     */
    @Test
    void declined_deletesThePendingSubscription() {
        Subscription pending = pendingSubscription();
        when(subscriptionRepository.findById(7L)).thenReturn(Optional.of(pending));

        PaymentConfirmationResponse response = subscriptionService.confirmPayment(7L, PaymentOutcome.DECLINED);

        assertEquals("DECLINED", response.status());
        assertNull(response.subscriptionId());
        verify(subscriptionRepository).delete(pending);
    }

    /**
     * Rule: one current subscription per user. Run 15 changes the message to
     * "You already have a subscription" (SPEC-R2 7.2; idea.md Constraints) and the lookup to the
     * current-subscription query (fixture change).
     * Sends: checkout (acknowledged) while the user's ACTIVE subscription ends in 10 days.
     * Expects: ApiException 409 "You already have a subscription"; nothing saved.
     */
    @Test
    void secondCheckoutWhileActive_is409() {
        Plan premium = premium();
        when(planRepository.findById(2L)).thenReturn(Optional.of(premium));
        Subscription active = pendingSubscription();
        active.activate(NOW.plus(Duration.ofDays(10)));
        givenCurrent(active);
        CheckoutRequest request = new CheckoutRequest(2L, BillingInterval.MONTHLY, true);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.checkout(USER, request));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("You already have a subscription", error.getMessage());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    // ------------------------------------------------------------ run 15: invoices

    /**
     * Run 15, AC-2. Rule (SPEC-R2 7.1): the PAID confirmation also writes one INITIAL invoice.
     * Sends: confirmPayment(7, PAID) for a PENDING Premium MONTHLY subscription in EUR.
     * Expects: exactly one invoice saved: this subscription, user 42, kind INITIAL, amount 14.99,
     * currency EUR, outcome PAID, created at NOW.
     */
    @Test
    void paid_writesOneInitialInvoice_monthlyPriceInSubscriptionCurrency() {
        Subscription pending = pendingSubscription();
        when(subscriptionRepository.findById(7L)).thenReturn(Optional.of(pending));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.confirmPayment(7L, PaymentOutcome.PAID);

        ArgumentCaptor<Invoice> saved = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, times(1)).save(saved.capture());
        Invoice invoice = saved.getValue();
        assertEquals(pending, invoice.getSubscription());
        assertEquals(Long.valueOf(42L), invoice.getUserId());
        assertEquals(Invoice.Kind.INITIAL, invoice.getKind());
        assertEquals(0, new BigDecimal("14.99").compareTo(invoice.getAmount()), "amount " + invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(NOW, invoice.getCreatedAt());
    }

    /**
     * Run 15, AC-2. Rule: the INITIAL invoice uses the price for the subscription's interval.
     * Sends: confirmPayment(7, PAID) for a PENDING Premium ANNUAL subscription in EUR.
     * Expects: one INITIAL invoice of 149.99 EUR, PAID.
     */
    @Test
    void paid_annual_invoicesTheAnnualPrice() {
        Subscription pending = new Subscription(42L, premium(), BillingInterval.ANNUAL, "EUR", NOW, "2026-12", NOW);
        when(subscriptionRepository.findById(7L)).thenReturn(Optional.of(pending));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.confirmPayment(7L, PaymentOutcome.PAID);

        ArgumentCaptor<Invoice> saved = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, times(1)).save(saved.capture());
        assertEquals(Invoice.Kind.INITIAL, saved.getValue().getKind());
        assertEquals(0, new BigDecimal("149.99").compareTo(saved.getValue().getAmount()),
                "amount " + saved.getValue().getAmount());
        assertEquals(Invoice.Outcome.PAID, saved.getValue().getOutcome());
    }

    /**
     * Run 15, AC-2. Rule: a DECLINED checkout leaves no invoice (the subscription is deleted).
     * Sends: confirmPayment(7, DECLINED) for a PENDING subscription.
     * Expects: no invoice saved.
     */
    @Test
    void declined_writesNoInvoice() {
        when(subscriptionRepository.findById(7L)).thenReturn(Optional.of(pendingSubscription()));

        subscriptionService.confirmPayment(7L, PaymentOutcome.DECLINED);

        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 15, AC-2. Rule (SPEC-R2 7.2): the invoice list is the user's invoices, newest first,
     * as response records.
     * Sends: listInvoices(user 42); the repository returns a RENEWAL (Jan 8) then the INITIAL (Dec 8).
     * Expects: two InvoiceResponses in that order with kind, amount, currency, outcome, createdAt.
     */
    @Test
    void listInvoices_newestFirst_mappedToResponses() {
        Subscription active = activeSubscription(Instant.parse("2027-02-08T12:00:00Z"));
        Invoice renewal = new Invoice(active, 42L, Invoice.Kind.RENEWAL, new BigDecimal("14.99"), "EUR",
                Invoice.Outcome.FAILED, Instant.parse("2027-01-08T12:00:00Z"));
        Invoice initial = new Invoice(active, 42L, Invoice.Kind.INITIAL, new BigDecimal("14.99"), "EUR",
                Invoice.Outcome.PAID, NOW);
        when(invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(42L)).thenReturn(List.of(renewal, initial));

        List<InvoiceResponse> invoices = subscriptionService.listInvoices(USER);

        assertEquals(2, invoices.size());
        assertEquals("RENEWAL", invoices.get(0).kind());
        assertEquals("FAILED", invoices.get(0).outcome());
        assertEquals(Instant.parse("2027-01-08T12:00:00Z"), invoices.get(0).createdAt());
        assertEquals("INITIAL", invoices.get(1).kind());
        assertEquals("PAID", invoices.get(1).outcome());
        assertEquals(0, new BigDecimal("14.99").compareTo(invoices.get(1).amount()));
        assertEquals("EUR", invoices.get(1).currency());
        assertEquals(NOW, invoices.get(1).createdAt());
    }

    // ------------------------------------------------- run 15: current subscription

    /**
     * Run 15, AC-3. Rule (SPEC-R2 7.2): the current answer carries the new fields.
     * Sends: getCurrentSubscription(user 42) with an ACTIVE subscription ending 2026-12-31.
     * Expects: status ACTIVE, hasAccess true, canceledAt null, graceEndsAt null,
     * paymentMethodStatus "OK", pendingChange null.
     */
    @Test
    void current_active_includesNewFields() {
        givenCurrent(activeSubscription(DEC_31));

        CurrentSubscriptionResponse current = subscriptionService.getCurrentSubscription(USER);

        assertEquals("ACTIVE", current.status());
        assertEquals(DEC_31, current.periodEnd());
        assertTrue(current.hasAccess());
        assertNull(current.canceledAt());
        assertNull(current.graceEndsAt());
        assertEquals("OK", current.paymentMethodStatus());
        assertNull(current.pendingChange());
    }

    /**
     * Run 15, AC-3. Rule (SPEC-R2 7.2): graceEndsAt is grace_started_at + 7 days.
     * Sends: getCurrentSubscription(user 42) with a GRACE subscription whose grace started 2 days ago.
     * Expects: status GRACE, graceEndsAt = grace start + 7 days, hasAccess true.
     */
    @Test
    void current_grace_hasGraceEndsAt() {
        Instant graceStart = NOW.minus(Duration.ofDays(2));
        Subscription grace = activeSubscription(graceStart);
        grace.startGrace(graceStart);
        givenCurrent(grace);

        CurrentSubscriptionResponse current = subscriptionService.getCurrentSubscription(USER);

        assertEquals("GRACE", current.status());
        assertEquals(graceStart.plus(Duration.ofDays(7)), current.graceEndsAt());
        assertTrue(current.hasAccess());
        assertEquals("OK", current.paymentMethodStatus());
    }

    /**
     * Run 15, AC-3 (idea.md "Done when" 4). Rule: a CANCELED subscription is still current before
     * its period end.
     * Sends: getCurrentSubscription(user 42); the newest subscription was canceled yesterday and
     * ends 2026-12-31.
     * Expects: status "CANCELED", canceledAt set, periodEnd 2026-12-31, hasAccess true.
     */
    @Test
    void current_canceledBeforePeriodEnd_isReturned() {
        Subscription canceled = activeSubscription(DEC_31);
        canceled.cancel(NOW.minus(Duration.ofDays(1)));
        givenCurrent(canceled);

        CurrentSubscriptionResponse current = subscriptionService.getCurrentSubscription(USER);

        assertEquals("CANCELED", current.status());
        assertEquals(NOW.minus(Duration.ofDays(1)), current.canceledAt());
        assertEquals(DEC_31, current.periodEnd());
        assertTrue(current.hasAccess());
    }

    /**
     * Run 15, AC-3 (idea.md "Done when" 4). Rule: after its period end a CANCELED subscription is
     * not current.
     * Sends: getCurrentSubscription(user 42); the newest subscription is CANCELED and ended
     * yesterday.
     * Expects: ApiException 404 "No active subscription".
     */
    @Test
    void current_canceledAfterPeriodEnd_is404() {
        Subscription canceled = activeSubscription(NOW.minus(Duration.ofDays(1)));
        canceled.cancel(NOW.minus(Duration.ofDays(10)));
        givenCurrent(canceled);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.getCurrentSubscription(USER));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("No active subscription", error.getMessage());
    }

    /**
     * Run 15, AC-4. Rule (SPEC-R2 7.2): a CANCELED subscription before its end still blocks a new
     * checkout.
     * Sends: checkout (acknowledged) while the current subscription is CANCELED and ends 2026-12-31.
     * Expects: ApiException 409 "You already have a subscription"; nothing saved.
     */
    @Test
    void checkoutWhileCanceledButNotEnded_is409() {
        when(planRepository.findById(2L)).thenReturn(Optional.of(premium()));
        Subscription canceled = activeSubscription(DEC_31);
        canceled.cancel(NOW.minus(Duration.ofDays(1)));
        givenCurrent(canceled);
        CheckoutRequest request = new CheckoutRequest(2L, BillingInterval.MONTHLY, true);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.checkout(USER, request));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("You already have a subscription", error.getMessage());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    // ---------------------------------------------------------- run 15: cancellation

    /**
     * Run 15, AC-4 (idea.md "Done when" 3). Rule (SPEC-R2 7.3): cancel turns ACTIVE into
     * CANCELED at period end: canceled_at = now, period_end unchanged, access continues, no invoice.
     * Sends: cancel(user 42) with an ACTIVE subscription ending 2026-12-31.
     * Expects: entity status CANCELED, canceledAt NOW, periodEnd 2026-12-31; response status
     * "CANCELED", canceledAt NOW, hasAccess true; no invoice saved.
     */
    @Test
    void cancel_active_becomesCanceled_keepsPeriodEnd() {
        Subscription active = activeSubscription(DEC_31);
        givenCurrent(active);

        CurrentSubscriptionResponse response = subscriptionService.cancel(USER);

        assertEquals(SubscriptionStatus.CANCELED, active.getStatus());
        assertEquals(NOW, active.getCanceledAt());
        assertEquals(DEC_31, active.getPeriodEnd());
        assertEquals("CANCELED", response.status());
        assertEquals(NOW, response.canceledAt());
        assertEquals(DEC_31, response.periodEnd());
        assertTrue(response.hasAccess());
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 15, AC-4. EDGE CASE. Rule (SPEC-R2 7.3): only ACTIVE can be canceled; with only a PENDING
     * checkout (which is never current) or nothing at all there is nothing to cancel.
     * Sends: cancel(user 42) while the current-subscription query finds nothing.
     * Expects: ApiException 409 "Only an active subscription can be canceled".
     */
    @Test
    void cancel_withNoCurrent_is409() {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.cancel(USER));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Only an active subscription can be canceled", error.getMessage());
    }

    /**
     * Run 15, AC-4. EDGE CASE. Rule (SPEC-R2 7.3): a GRACE subscription is current but not ACTIVE,
     * so it cannot be canceled.
     * Sends: cancel(user 42) with a GRACE subscription.
     * Expects: ApiException 409 "Only an active subscription can be canceled"; status stays GRACE.
     */
    @Test
    void cancel_grace_is409() {
        Subscription grace = activeSubscription(NOW.minus(Duration.ofDays(1)));
        grace.startGrace(NOW.minus(Duration.ofDays(1)));
        givenCurrent(grace);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.cancel(USER));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Only an active subscription can be canceled", error.getMessage());
        assertEquals(SubscriptionStatus.GRACE, grace.getStatus());
    }

    // ------------------------------------------------------------------ helpers

    /** @return a PENDING MONTHLY Premium subscription of user 42, created at NOW */
    private static Subscription pendingSubscription() {
        return new Subscription(42L, premium(), BillingInterval.MONTHLY, "EUR", NOW, "2026-12", NOW);
    }

    /** @return a Premium MONTHLY EUR subscription of user 42, paid, with this period end */
    private static Subscription activeSubscription(Instant periodEnd) {
        Subscription subscription = pendingSubscription();
        subscription.activate(periodEnd);
        return subscription;
    }

    /** Makes the current-subscription query return this subscription for user 42. */
    private void givenCurrent(Subscription subscription) {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscription));
    }

    /** @return the seeded Premium plan */
    private static Plan premium() {
        return new Plan("Premium", 2, 2, new BigDecimal("14.99"), new BigDecimal("149.99"));
    }

    /**
     * Run 15 review. Rule (SPEC-R2 7.2): exactly ACTIVE, GRACE, PAST_DUE and CANCELED count as
     * "current"; PENDING and EXPIRED never do (an unpaid checkout must not block a new one).
     * Sends: getCurrentSubscription(user 42) and captures the statuses passed to the repository.
     * Expects: exactly [ACTIVE, GRACE, PAST_DUE, CANCELED].
     */
    @Test
    void current_asksForExactlyTheFourCurrentStatuses() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<SubscriptionStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), statuses.capture()))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> subscriptionService.getCurrentSubscription(USER));

        assertEquals(Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.GRACE, SubscriptionStatus.PAST_DUE,
                SubscriptionStatus.CANCELED), new HashSet<>(statuses.getValue()));
        assertEquals(4, statuses.getValue().size());
    }

    /**
     * Run 15 review. Rule (SPEC-R2 7.2): once a CANCELED subscription's period has ended, checkout
     * works again.
     * Sends: checkout(user 42, Premium monthly) whose newest subscription is CANCELED with periodEnd
     * one day before NOW.
     * Expects: no exception; a new PENDING subscription is saved.
     */
    @Test
    void checkoutAfterCanceledPlanEnded_works() {
        when(planRepository.findById(2L)).thenReturn(Optional.of(premium()));
        Subscription ended = activeSubscription(NOW.minus(Duration.ofDays(1)));
        ended.cancel(NOW.minus(Duration.ofDays(10)));
        givenCurrent(ended);
        when(subscriptionRepository.save(any(Subscription.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.checkout(USER, new CheckoutRequest(2L, BillingInterval.MONTHLY, true));

        verify(subscriptionRepository).save(any(Subscription.class));
    }

    // ------------------------------------------------ run 16: processDue (renewal job)

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md Behavior 1): a CANCELED subscription whose period
     * has ended becomes EXPIRED; one whose period has not ended is left alone.
     * Sends: processDue(NOW) with a CANCELED subscription that ended one day ago and another
     * CANCELED one that ends 2026-12-31.
     * Expects: the first is EXPIRED and saved; the second stays CANCELED and is not saved; no
     * invoice is written.
     */
    @Test
    void processDue_canceledPastEnd_becomesExpired() {
        Subscription ended = activeSubscription(NOW.minus(Duration.ofDays(1)));
        ended.cancel(NOW.minus(Duration.ofDays(20)));
        Subscription notEnded = activeSubscription(DEC_31);
        notEnded.cancel(NOW.minus(Duration.ofDays(1)));
        givenStored(ended, notEnded);

        subscriptionService.processDue(NOW);

        assertEquals(SubscriptionStatus.EXPIRED, ended.getStatus());
        verify(subscriptionRepository).save(ended);
        assertEquals(SubscriptionStatus.CANCELED, notEnded.getStatus());
        verify(subscriptionRepository, never()).save(notEnded);
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md Behavior 2, method OK): an ACTIVE subscription past
     * its period end is renewed: one RENEWAL invoice PAID at the monthly price in the
     * subscription's currency, and the period end moves one calendar month forward from its old
     * value.
     * Sends: processDue(NOW) with an ACTIVE Premium MONTHLY EUR subscription (method OK) whose
     * period ended 2026-12-07T12:00:00Z.
     * Expects: one invoice: RENEWAL, PAID, 14.99, EUR, user 42, created at NOW; status ACTIVE;
     * period end 2027-01-07T12:00:00Z; the subscription is saved.
     */
    @Test
    void processDue_activePastEnd_methodOk_renewsOneMonth() {
        Subscription due = activeSubscription(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(due);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.processDue(NOW);

        Invoice invoice = onlySavedInvoice();
        assertEquals(due, invoice.getSubscription());
        assertEquals(Long.valueOf(42L), invoice.getUserId());
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(0, new BigDecimal("14.99").compareTo(invoice.getAmount()), "amount " + invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(NOW, invoice.getCreatedAt());
        assertEquals(SubscriptionStatus.ACTIVE, due.getStatus());
        assertEquals(Instant.parse("2027-01-07T12:00:00Z"), due.getPeriodEnd());
        verify(subscriptionRepository).save(due);
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; contract "one interval = one calendar year (ANNUAL)"): an
     * ANNUAL renewal charges the annual price and moves the period end one year forward.
     * Sends: processDue(NOW) with an ACTIVE Premium ANNUAL EUR subscription whose period ended
     * 2026-12-07T12:00:00Z.
     * Expects: one RENEWAL invoice PAID of 149.99 EUR; status ACTIVE; period end 2027-12-07T12:00:00Z.
     */
    @Test
    void processDue_activePastEnd_annual_renewsOneYear() {
        Subscription due = new Subscription(42L, premium(), BillingInterval.ANNUAL, "EUR", NOW, "2026-12", NOW);
        due.activate(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(due);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.processDue(NOW);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(0, new BigDecimal("149.99").compareTo(invoice.getAmount()), "amount " + invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(SubscriptionStatus.ACTIVE, due.getStatus());
        assertEquals(Instant.parse("2027-12-07T12:00:00Z"), due.getPeriodEnd());
    }

    /**
     * Run 16, AC-1. EDGE CASE. Rule: an ACTIVE subscription whose period has not ended yet is not
     * renewed early.
     * Sends: processDue(NOW) with an ACTIVE subscription ending 2026-12-31.
     * Expects: no invoice; period end and status unchanged; not saved.
     */
    @Test
    void processDue_activeNotYetDue_isLeftAlone() {
        Subscription notDue = activeSubscription(DEC_31);
        givenStored(notDue);

        subscriptionService.processDue(NOW);

        verify(invoiceRepository, never()).save(any(Invoice.class));
        assertEquals(SubscriptionStatus.ACTIVE, notDue.getStatus());
        assertEquals(DEC_31, notDue.getPeriodEnd());
        verify(subscriptionRepository, never()).save(notDue);
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md Behavior 2, method FAILING): the renewal fails, a
     * RENEWAL invoice FAILED is written and the 7-day grace period starts now.
     * Sends: processDue(NOW) with an ACTIVE Premium MONTHLY EUR subscription whose payment method
     * is FAILING and whose period ended 2026-12-07T12:00:00Z.
     * Expects: one invoice RENEWAL FAILED; status GRACE; graceStartedAt NOW; period end unchanged;
     * saved.
     */
    @Test
    void processDue_activePastEnd_methodFailing_startsGrace() {
        Instant oldEnd = Instant.parse("2026-12-07T12:00:00Z");
        Subscription due = activeSubscription(oldEnd);
        due.setPaymentMethodStatus("FAILING");
        givenStored(due);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.processDue(NOW);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.FAILED, invoice.getOutcome());
        assertEquals(due, invoice.getSubscription());
        assertEquals(SubscriptionStatus.GRACE, due.getStatus());
        assertEquals(NOW, due.getGraceStartedAt());
        assertEquals(oldEnd, due.getPeriodEnd());
        verify(subscriptionRepository).save(due);
    }

    /**
     * Run 16, AC-1. EDGE CASE. Rule (SPEC-R2 7.4; idea.md Behavior 3): GRACE lasts 7 days; on day 6
     * the subscription stays in GRACE. The GRACE query is asked for "grace started at or before
     * now minus exactly 7 days".
     * Sends: processDue(NOW) with a GRACE subscription whose grace started 6 days ago.
     * Expects: the moment passed to findByStatusAndGraceStartedAtLessThanEqual(GRACE, ...) is
     * 2026-12-01T12:00:00Z; the subscription stays GRACE and is not saved.
     */
    @Test
    void processDue_graceSixDays_staysGrace() {
        Subscription grace = graceSubscription(NOW.minus(Duration.ofDays(6)));
        givenStored(grace);

        subscriptionService.processDue(NOW);

        ArgumentCaptor<Instant> moment = ArgumentCaptor.forClass(Instant.class);
        verify(subscriptionRepository).findByStatusAndGraceStartedAtLessThanEqual(eq(SubscriptionStatus.GRACE),
                moment.capture());
        assertEquals(Instant.parse("2026-12-01T12:00:00Z"), moment.getValue());
        assertEquals(SubscriptionStatus.GRACE, grace.getStatus());
        verify(subscriptionRepository, never()).save(grace);
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md Behavior 3): after exactly 7 days of GRACE the
     * subscription becomes PAST_DUE; only the subscription the query returned changes.
     * Sends: processDue(NOW) with one GRACE subscription whose grace started exactly 7 days ago and
     * another whose grace started 6 days ago.
     * Expects: the first is PAST_DUE and saved; the second stays GRACE and is not saved; no invoice.
     */
    @Test
    void processDue_graceSevenDays_becomesPastDue() {
        Subscription over = graceSubscription(NOW.minus(Duration.ofDays(7)));
        Subscription notOver = graceSubscription(NOW.minus(Duration.ofDays(6)));
        givenStored(over, notOver);

        subscriptionService.processDue(NOW);

        assertEquals(SubscriptionStatus.PAST_DUE, over.getStatus());
        verify(subscriptionRepository).save(over);
        assertEquals(SubscriptionStatus.GRACE, notOver.getStatus());
        verify(subscriptionRepository, never()).save(notOver);
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 16, AC-2. Rule (idea.md Constraints; contract "each subscription in its own try/catch"):
     * one subscription that throws does not stop the next one from being processed, and
     * processDue itself does not throw.
     * Sends: processDue(NOW) with two due ACTIVE subscriptions (method OK); saving the first one's
     * invoice throws a RuntimeException, the second save works.
     * Expects: no exception from processDue; the second is renewed (ACTIVE, period end
     * 2027-01-07T12:00:00Z) and saved; two invoice saves were attempted.
     */
    @Test
    void processDue_oneThrows_nextIsStillRenewed() {
        Subscription first = activeSubscription(Instant.parse("2026-12-06T12:00:00Z"));
        Subscription second = activeSubscription(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(first, second);
        when(invoiceRepository.save(any(Invoice.class)))
                .thenThrow(new RuntimeException("simulated database failure"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertDoesNotThrow(() -> subscriptionService.processDue(NOW));

        verify(invoiceRepository, times(2)).save(any(Invoice.class));
        assertEquals(SubscriptionStatus.ACTIVE, second.getStatus());
        assertEquals(Instant.parse("2027-01-07T12:00:00Z"), second.getPeriodEnd());
        verify(subscriptionRepository).save(second);
    }

    /**
     * Run 16 review. Rule: when a user changed a due subscription after the job read it, the
     * job's save is refused (@Version) and no RENEWAL invoice is written for it; the next due
     * subscription is still renewed and invoiced.
     * Sends: processDue(NOW) with two due ACTIVE subscriptions; saving the first throws
     * ObjectOptimisticLockingFailureException.
     * Expects: no exception; exactly one invoice saved, for the second subscription.
     */
    @Test
    void processDue_changedMeanwhile_noInvoiceForIt() {
        Subscription first = activeSubscription(Instant.parse("2026-12-06T12:00:00Z"));
        Subscription second = activeSubscription(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(first, second);
        when(subscriptionRepository.save(first)).thenThrow(new ObjectOptimisticLockingFailureException(Subscription.class, 9L));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertDoesNotThrow(() -> subscriptionService.processDue(NOW));

        ArgumentCaptor<Invoice> invoices = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, times(1)).save(invoices.capture());
        assertSame(second, invoices.getValue().getSubscription());
    }

    // ------------------------------------------------------- run 16: payment recovery

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md "payment-recovery"): PAID from GRACE writes a
     * RENEWAL invoice PAID, makes the subscription ACTIVE with method OK and no grace, and moves
     * the period end one month after its old value (which is after now).
     * Sends: recoverPayment(user 42, PAID); the current subscription is GRACE (method FAILING,
     * period ended 2026-12-06T12:00:00Z, grace started then).
     * Expects: one invoice RENEWAL PAID 14.99 EUR; status ACTIVE; method "OK"; graceStartedAt null;
     * period end 2027-01-06T12:00:00Z; saved; the response says ACTIVE and hasAccess true.
     */
    @Test
    void recoverPayment_paidFromGrace_becomesActive() {
        Subscription grace = graceSubscription(Instant.parse("2026-12-06T12:00:00Z"));
        givenCurrent(grace);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CurrentSubscriptionResponse response = subscriptionService.recoverPayment(USER, PaymentOutcome.PAID);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(0, new BigDecimal("14.99").compareTo(invoice.getAmount()), "amount " + invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(SubscriptionStatus.ACTIVE, grace.getStatus());
        assertEquals("OK", grace.getPaymentMethodStatus());
        assertNull(grace.getGraceStartedAt());
        assertEquals(Instant.parse("2027-01-06T12:00:00Z"), grace.getPeriodEnd());
        verify(subscriptionRepository).save(grace);
        assertEquals("ACTIVE", response.status());
        assertTrue(response.hasAccess());
        assertEquals("OK", response.paymentMethodStatus());
    }

    /**
     * Run 16, AC-1. EDGE CASE. Rule (SPEC-R2 7.4; contract: "or now + one interval if that is not
     * after now"): PAID from PAST_DUE whose old period end plus one month is still in the past
     * starts a fresh month from now.
     * Sends: recoverPayment(user 42, PAID); the current subscription is PAST_DUE with period end
     * 2026-10-29T12:00:00Z (one month later, Nov 29, is before NOW).
     * Expects: invoice RENEWAL PAID; status ACTIVE; period end 2027-01-08T12:00:00Z (NOW + 1 month);
     * hasAccess true.
     */
    @Test
    void recoverPayment_paidFromPastDue_longAgo_startsFromNow() {
        Subscription pastDue = graceSubscription(Instant.parse("2026-10-29T12:00:00Z"));
        pastDue.markPastDue();
        givenCurrent(pastDue);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CurrentSubscriptionResponse response = subscriptionService.recoverPayment(USER, PaymentOutcome.PAID);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(SubscriptionStatus.ACTIVE, pastDue.getStatus());
        assertEquals(Instant.parse("2027-01-08T12:00:00Z"), pastDue.getPeriodEnd());
        assertNull(pastDue.getGraceStartedAt());
        assertEquals("OK", pastDue.getPaymentMethodStatus());
        assertTrue(response.hasAccess());
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4): PAID from PAST_DUE whose old period end plus one month is
     * still ahead keeps the old billing date.
     * Sends: recoverPayment(user 42, PAID); the current subscription is PAST_DUE with period end
     * 2026-11-30T12:00:00Z (one month later, Dec 30, is after NOW).
     * Expects: status ACTIVE; period end 2026-12-30T12:00:00Z.
     */
    @Test
    void recoverPayment_paidFromPastDue_recent_keepsBillingDate() {
        Subscription pastDue = graceSubscription(Instant.parse("2026-11-30T12:00:00Z"));
        pastDue.markPastDue();
        givenCurrent(pastDue);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.recoverPayment(USER, PaymentOutcome.PAID);

        assertEquals(SubscriptionStatus.ACTIVE, pastDue.getStatus());
        assertEquals(Instant.parse("2026-12-30T12:00:00Z"), pastDue.getPeriodEnd());
    }

    /**
     * Run 16, AC-1. Rule (SPEC-R2 7.4; idea.md: "DECLINED → RENEWAL invoice FAILED, nothing else
     * changes").
     * Sends: recoverPayment(user 42, DECLINED); the current subscription is GRACE (method FAILING,
     * period ended 2026-12-06T12:00:00Z, grace started then).
     * Expects: one invoice RENEWAL FAILED; status GRACE, period end, graceStartedAt and method
     * unchanged; the response still says GRACE.
     */
    @Test
    void recoverPayment_declined_writesFailedInvoice_changesNothingElse() {
        Instant oldEnd = Instant.parse("2026-12-06T12:00:00Z");
        Subscription grace = graceSubscription(oldEnd);
        givenCurrent(grace);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CurrentSubscriptionResponse response = subscriptionService.recoverPayment(USER, PaymentOutcome.DECLINED);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.FAILED, invoice.getOutcome());
        assertEquals(SubscriptionStatus.GRACE, grace.getStatus());
        assertEquals(oldEnd, grace.getPeriodEnd());
        assertEquals(oldEnd, grace.getGraceStartedAt());
        assertEquals("FAILING", grace.getPaymentMethodStatus());
        assertEquals("GRACE", response.status());
    }

    /**
     * Run 16, AC-1. EDGE CASE. Rule (SPEC-R2 7.4): only GRACE or PAST_DUE have a payment to recover.
     * Sends: recoverPayment(user 42, PAID) while the current subscription is ACTIVE until 2026-12-31.
     * Expects: ApiException 409 "This subscription has no payment to recover"; no invoice; status
     * and period end unchanged.
     */
    @Test
    void recoverPayment_active_is409() {
        Subscription active = activeSubscription(DEC_31);
        givenCurrent(active);

        ApiException error = assertThrows(ApiException.class,
                () -> subscriptionService.recoverPayment(USER, PaymentOutcome.PAID));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("This subscription has no payment to recover", error.getMessage());
        verify(invoiceRepository, never()).save(any(Invoice.class));
        assertEquals(SubscriptionStatus.ACTIVE, active.getStatus());
        assertEquals(DEC_31, active.getPeriodEnd());
    }

    // ------------------------------------------------ run 16: simulated payment method

    /**
     * Run 16, AC-3. Rule (idea.md Behavior; D-68): the simulated payment method can be set to
     * FAILING; it is saved and returned in the current subscription.
     * Sends: setSimulatedPaymentMethod(user 42, "FAILING") with an ACTIVE subscription.
     * Expects: the entity's paymentMethodStatus is "FAILING"; saved; response paymentMethodStatus
     * "FAILING", status ACTIVE.
     */
    @Test
    void setSimulatedPaymentMethod_failing_isSavedAndReturned() {
        Subscription active = activeSubscription(DEC_31);
        givenCurrent(active);

        CurrentSubscriptionResponse response = subscriptionService.setSimulatedPaymentMethod(USER, "FAILING");

        assertEquals("FAILING", active.getPaymentMethodStatus());
        verify(subscriptionRepository).save(active);
        assertEquals("FAILING", response.paymentMethodStatus());
        assertEquals("ACTIVE", response.status());
    }

    /**
     * Run 16, AC-3. Rule: setting it back to OK works too.
     * Sends: setSimulatedPaymentMethod(user 42, "OK") with an ACTIVE subscription whose method is FAILING.
     * Expects: paymentMethodStatus "OK" on the entity and in the response; saved.
     */
    @Test
    void setSimulatedPaymentMethod_ok_isSaved() {
        Subscription active = activeSubscription(DEC_31);
        active.setPaymentMethodStatus("FAILING");
        givenCurrent(active);

        CurrentSubscriptionResponse response = subscriptionService.setSimulatedPaymentMethod(USER, "OK");

        assertEquals("OK", active.getPaymentMethodStatus());
        verify(subscriptionRepository).save(active);
        assertEquals("OK", response.paymentMethodStatus());
    }

    /**
     * Run 16, AC-3. EDGE CASE. Rule (contract): only "OK" or "FAILING" are accepted.
     * Sends: setSimulatedPaymentMethod(user 42, "BROKEN") with an ACTIVE subscription.
     * Expects: ApiException 400 "Choose OK or FAILING"; the method stays "OK"; nothing saved.
     */
    @Test
    void setSimulatedPaymentMethod_unknownValue_is400() {
        Subscription active = activeSubscription(DEC_31);
        // lenient: the value may be checked before or after the current subscription is looked up.
        lenient().when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(active));

        ApiException error = assertThrows(ApiException.class,
                () -> subscriptionService.setSimulatedPaymentMethod(USER, "BROKEN"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Choose OK or FAILING", error.getMessage());
        assertEquals("OK", active.getPaymentMethodStatus());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    /**
     * Run 16, AC-3. EDGE CASE. Rule (contract): with no current subscription there is no payment
     * method to set.
     * Sends: setSimulatedPaymentMethod(user 42, "FAILING") while the current query finds nothing.
     * Expects: ApiException 404 "No active subscription".
     */
    @Test
    void setSimulatedPaymentMethod_noCurrent_is404() {
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> subscriptionService.setSimulatedPaymentMethod(USER, "FAILING"));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("No active subscription", error.getMessage());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    // ------------------------------------------------------------ run 16: helpers

    /**
     * A GRACE Premium MONTHLY EUR subscription of user 42 with method FAILING: its period ended at
     * {@code graceStart}, when the renewal failed.
     *
     * @param graceStart when the period ended and grace started
     * @return the subscription
     */
    private static Subscription graceSubscription(Instant graceStart) {
        Subscription subscription = activeSubscription(graceStart);
        subscription.setPaymentMethodStatus("FAILING");
        subscription.startGrace(graceStart);
        return subscription;
    }

    /**
     * Makes the two job queries behave like the database for these stored subscriptions:
     * {@code findByStatusAndPeriodEndBefore} returns those in the status whose period end is
     * strictly before the moment, and {@code findByStatusAndGraceStartedAtLessThanEqual} those whose
     * grace started at or before it (in the order given).
     *
     * @param stored the subscriptions "in the table"
     */
    private void givenStored(Subscription... stored) {
        lenient().when(subscriptionRepository.findByStatusAndPeriodEndBefore(any(), any())).thenAnswer(invocation -> {
            SubscriptionStatus status = invocation.getArgument(0);
            Instant moment = invocation.getArgument(1);
            List<Subscription> found = new ArrayList<>();
            for (Subscription subscription : stored) {
                if (subscription.getStatus() == status && subscription.getPeriodEnd() != null
                        && subscription.getPeriodEnd().isBefore(moment)) {
                    found.add(subscription);
                }
            }
            return found;
        });
        lenient().when(subscriptionRepository.findByStatusAndGraceStartedAtLessThanEqual(any(), any())).thenAnswer(invocation -> {
            SubscriptionStatus status = invocation.getArgument(0);
            Instant moment = invocation.getArgument(1);
            List<Subscription> found = new ArrayList<>();
            for (Subscription subscription : stored) {
                if (subscription.getStatus() == status && subscription.getGraceStartedAt() != null
                        && !subscription.getGraceStartedAt().isAfter(moment)) {
                    found.add(subscription);
                }
            }
            return found;
        });
    }

    /** @return the one invoice saved during the test (fails if there were none or several) */
    private Invoice onlySavedInvoice() {
        ArgumentCaptor<Invoice> saved = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, times(1)).save(saved.capture());
        return saved.getValue();
    }

    // ------------------------------------------------------- run 17: plan changes

    // The "now" of the worked example in run 17's idea.md: 15 of the 31 days of the period are left.
    private static final Instant DEC_16 = Instant.parse("2026-12-16T00:00:00Z");

    /**
     * Run 17, AC-1 (idea.md "Done when" 2). Rule (SPEC-R2 7.5): prorated amount = (new − old) ×
     * seconds left ÷ seconds in the period, half-up to 2 decimals; the period starts one interval
     * before period end (2026-11-30, so 31 days, 15 left).
     * Sends: prorate(14.99, 19.99, now 2026-12-16T00:00Z, end 2026-12-31T00:00Z, MONTHLY).
     * Expects: exactly 2.42 with scale 2 (5.00 × 15 ÷ 31 = 2.419...).
     */
    @Test
    void prorate_workedExample_is2_42() {
        BigDecimal amount = SubscriptionService.prorate(new BigDecimal("14.99"), new BigDecimal("19.99"),
                DEC_16, DEC_31, BillingInterval.MONTHLY);

        // assertEquals on BigDecimal compares the scale too: "2.42" and "2.420" are different.
        assertEquals(new BigDecimal("2.42"), amount);
    }

    /**
     * Run 17, AC-1. EDGE CASE. Rule (SPEC-R2 7.5): rounding is half-up, not half-even.
     * Sends: prorate(10.00, 10.01, now exactly half-way through the 31-day period ending
     * 2026-12-31 (2026-12-15T12:00Z), MONTHLY); the exact value is 0.005.
     * Expects: 0.01 (half-even would give 0.00).
     */
    @Test
    void prorate_exactHalfCent_roundsHalfUp() {
        BigDecimal amount = SubscriptionService.prorate(new BigDecimal("10.00"), new BigDecimal("10.01"),
                Instant.parse("2026-12-15T12:00:00Z"), DEC_31, BillingInterval.MONTHLY);

        assertEquals(new BigDecimal("0.01"), amount);
    }

    /**
     * Run 17, AC-1. EDGE CASE. Rule (contract: "seconds left never below 0"): after the period
     * end nothing is left to pay.
     * Sends: prorate(14.99, 19.99, now one day after the end 2026-12-31, MONTHLY).
     * Expects: 0.00 (scale 2).
     */
    @Test
    void prorate_afterPeriodEnd_isZero() {
        BigDecimal amount = SubscriptionService.prorate(new BigDecimal("14.99"), new BigDecimal("19.99"),
                DEC_31.plus(Duration.ofDays(1)), DEC_31, BillingInterval.MONTHLY);

        assertEquals(new BigDecimal("0.00"), amount);
    }

    /**
     * Run 17, AC-1. Rule (SPEC-R2 7.5): an annual period is one year long; at its very start the
     * full price difference is due.
     * Sends: prorate(149.99, 199.99, now 2026-12-31T00:00Z, end 2027-12-31T00:00Z, ANNUAL).
     * Expects: 50.00.
     */
    @Test
    void prorate_annual_atPeriodStart_isFullDifference() {
        BigDecimal amount = SubscriptionService.prorate(new BigDecimal("149.99"), new BigDecimal("199.99"),
                DEC_31, Instant.parse("2027-12-31T00:00:00Z"), BillingInterval.ANNUAL);

        assertEquals(new BigDecimal("50.00"), amount);
    }

    /**
     * Run 17, AC-1. Rule (SPEC-R2 7.5; idea.md Behavior): the quote shows the prorated amount in
     * the subscription's currency.
     * Sends: upgradeQuote(user 42, plan 3) at 2026-12-16T00:00Z with an ACTIVE Premium monthly EUR
     * subscription ending 2026-12-31T00:00Z.
     * Expects: planId 3, planName "Ultimate", proratedAmount 2.42, currency "EUR".
     */
    @Test
    void upgradeQuote_workedExample() {
        SubscriptionService service = serviceAt(DEC_16);
        givenCurrent(subscriptionWithId(DEC_31));
        when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));

        UpgradeQuoteResponse quote = service.upgradeQuote(USER, 3L);

        assertEquals(Long.valueOf(3L), quote.planId());
        assertEquals("Ultimate", quote.planName());
        assertEquals(new BigDecimal("2.42"), quote.proratedAmount());
        assertEquals("EUR", quote.currency());
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): an upgrade needs a higher tier; a lower or the
     * same plan is refused.
     * Sends: upgradeQuote(user 42, plan 1 Essential) and upgradeQuote(user 42, plan 2 Premium)
     * with an ACTIVE Premium subscription.
     * Expects: ApiException 400 "Choose a higher plan to upgrade" for both.
     */
    @Test
    void upgradeQuote_lowerOrEqualPlan_is400() {
        givenCurrent(subscriptionWithId(DEC_31));
        when(planRepository.findById(1L)).thenReturn(Optional.of(essential()));
        when(planRepository.findById(2L)).thenReturn(Optional.of(withId(premium(), 2L)));

        ApiException lower = assertThrows(ApiException.class, () -> subscriptionService.upgradeQuote(USER, 1L));
        ApiException equal = assertThrows(ApiException.class, () -> subscriptionService.upgradeQuote(USER, 2L));

        assertEquals(HttpStatus.BAD_REQUEST, lower.getStatus());
        assertEquals("Choose a higher plan to upgrade", lower.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, equal.getStatus());
        assertEquals("Choose a higher plan to upgrade", equal.getMessage());
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (contract): an unknown plan is 404.
     * Sends: upgradeQuote(user 42, plan 99) with an ACTIVE Premium subscription; plan 99 does not exist.
     * Expects: ApiException 404 "Plan not found".
     */
    @Test
    void upgradeQuote_unknownPlan_is404() {
        // lenient: the plan may be looked up before or after the current subscription.
        lenient().when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscriptionWithId(DEC_31)));
        when(planRepository.findById(99L)).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.upgradeQuote(USER, 99L));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("Plan not found", error.getMessage());
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5; contract): only an ACTIVE subscription can
     * change plan; GRACE, CANCELED and none are 409.
     * Sends: upgradeQuote(user 42, plan 3) with a GRACE subscription, then a CANCELED one, then none.
     * Expects: ApiException 409 "Only an active subscription can change plan" each time.
     */
    @Test
    void upgradeQuote_notActive_is409() {
        lenient().when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));
        Subscription grace = subscriptionWithId(NOW.minus(Duration.ofDays(1)));
        grace.startGrace(NOW.minus(Duration.ofDays(1)));
        Subscription canceled = subscriptionWithId(DEC_31);
        canceled.cancel(NOW.minus(Duration.ofDays(1)));
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(grace))
                .thenReturn(Optional.of(canceled))
                .thenReturn(Optional.empty());

        for (int attempt = 1; attempt <= 3; attempt++) {
            ApiException error = assertThrows(ApiException.class, () -> subscriptionService.upgradeQuote(USER, 3L));
            assertEquals(HttpStatus.CONFLICT, error.getStatus(), "attempt " + attempt);
            assertEquals("Only an active subscription can change plan", error.getMessage(), "attempt " + attempt);
        }
    }

    /**
     * Run 17, AC-2 (idea.md "Done when" 3). Rule (SPEC-R2 7.5): PAID writes an UPGRADE invoice
     * PAID for the prorated amount, changes the plan now, keeps period end, removes any pending
     * change, and answers with the current subscription.
     * Sends: upgrade(user 42, plan 3, PAID) at 2026-12-16T00:00Z; ACTIVE Premium monthly EUR
     * subscription 7 ending 2026-12-31T00:00Z with a pending change to Essential.
     * Expects: one invoice UPGRADE PAID 2.42 EUR at 2026-12-16; plan Ultimate; status ACTIVE;
     * period end 2026-12-31; the pending change of subscription 7 removed; the answer is a
     * CurrentSubscriptionResponse with planName "Ultimate".
     */
    @Test
    void upgrade_paid_changesPlanNow_invoicesProratedAmount() {
        SubscriptionService service = serviceAt(DEC_16);
        Subscription active = subscriptionWithId(DEC_31);
        givenCurrent(active);
        givenPending(new PendingPlanChange(7L, essential(), DEC_31, NOW));
        when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));

        Object result = service.upgrade(USER, 3L, PaymentOutcome.PAID);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.UPGRADE, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(new BigDecimal("2.42"), invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(DEC_16, invoice.getCreatedAt());
        assertEquals("Ultimate", active.getPlan().getName());
        assertEquals(SubscriptionStatus.ACTIVE, active.getStatus());
        assertEquals(DEC_31, active.getPeriodEnd());
        assertPendingRemoved(7L);
        CurrentSubscriptionResponse response = assertInstanceOf(CurrentSubscriptionResponse.class, result);
        assertEquals("Ultimate", response.planName());
        assertEquals(3, response.tierRank());
    }

    /**
     * Run 17, AC-2. Rule (SPEC-R2 7.5): DECLINED writes an UPGRADE invoice FAILED and nothing else
     * changes.
     * Sends: upgrade(user 42, plan 3, DECLINED) at 2026-12-16T00:00Z; ACTIVE Premium subscription 7
     * ending 2026-12-31T00:00Z.
     * Expects: one invoice UPGRADE FAILED 2.42; plan still Premium; period end unchanged; no
     * pending change removed; the answer is UpgradeDeclinedResponse("DECLINED", "Your upgrade was
     * not completed. Your plan has not changed.").
     */
    @Test
    void upgrade_declined_writesFailedInvoice_planUnchanged() {
        SubscriptionService service = serviceAt(DEC_16);
        Subscription active = subscriptionWithId(DEC_31);
        givenCurrent(active);
        when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));

        Object result = service.upgrade(USER, 3L, PaymentOutcome.DECLINED);

        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.UPGRADE, invoice.getKind());
        assertEquals(Invoice.Outcome.FAILED, invoice.getOutcome());
        assertEquals(new BigDecimal("2.42"), invoice.getAmount());
        assertEquals("Premium", active.getPlan().getName());
        assertEquals(DEC_31, active.getPeriodEnd());
        verify(pendingPlanChangeRepository, never()).deleteById(any());
        verify(pendingPlanChangeRepository, never()).delete(any());
        assertEquals(new UpgradeDeclinedResponse("DECLINED",
                "Your upgrade was not completed. Your plan has not changed."), result);
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): the upgrade itself refuses a plan that is not
     * higher, and a subscription that is not ACTIVE; no invoice either way.
     * Sends: upgrade(user 42, plan 1, PAID) with an ACTIVE Premium subscription; then
     * upgrade(user 42, plan 3, PAID) with a GRACE one.
     * Expects: 400 "Choose a higher plan to upgrade", then 409 "Only an active subscription can
     * change plan"; no invoice saved.
     */
    @Test
    void upgrade_lowerPlanOrNotActive_isRefused_noInvoice() {
        lenient().when(planRepository.findById(1L)).thenReturn(Optional.of(essential()));
        lenient().when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));
        Subscription grace = subscriptionWithId(NOW.minus(Duration.ofDays(1)));
        grace.startGrace(NOW.minus(Duration.ofDays(1)));
        when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscriptionWithId(DEC_31)))
                .thenReturn(Optional.of(grace));

        ApiException lower = assertThrows(ApiException.class,
                () -> subscriptionService.upgrade(USER, 1L, PaymentOutcome.PAID));
        ApiException notActive = assertThrows(ApiException.class,
                () -> subscriptionService.upgrade(USER, 3L, PaymentOutcome.PAID));

        assertEquals(HttpStatus.BAD_REQUEST, lower.getStatus());
        assertEquals("Choose a higher plan to upgrade", lower.getMessage());
        assertEquals(HttpStatus.CONFLICT, notActive.getStatus());
        assertEquals("Only an active subscription can change plan", notActive.getMessage());
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): a downgrade is scheduled for period end.
     * Sends: schedulePendingChange(user 42, plan 1 Essential) with an ACTIVE Premium subscription 7
     * ending 2026-12-31.
     * Expects: one PendingPlanChange saved for subscription 7, new plan Essential, effective
     * 2026-12-31, created NOW; answer PendingChangeResponse("Essential", 2026-12-31); plan still
     * Premium; no invoice.
     */
    @Test
    void schedulePendingChange_lowerPlan_isSavedForPeriodEnd() {
        Subscription active = subscriptionWithId(DEC_31);
        givenCurrent(active);
        when(planRepository.findById(1L)).thenReturn(Optional.of(essential()));

        PendingChangeResponse response = subscriptionService.schedulePendingChange(USER, 1L);

        ArgumentCaptor<PendingPlanChange> saved = ArgumentCaptor.forClass(PendingPlanChange.class);
        verify(pendingPlanChangeRepository).save(saved.capture());
        assertEquals(Long.valueOf(7L), saved.getValue().getSubscriptionId());
        assertEquals("Essential", saved.getValue().getNewPlan().getName());
        assertEquals(DEC_31, saved.getValue().getEffectiveAt());
        assertEquals(NOW, saved.getValue().getCreatedAt());
        assertEquals(new PendingChangeResponse("Essential", DEC_31), response);
        assertEquals("Premium", active.getPlan().getName());
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): a second downgrade request replaces the first (one row per
     * subscription, keyed by its id).
     * Sends: on an ACTIVE Ultimate subscription 7, schedulePendingChange(plan 1 Essential), then
     * schedulePendingChange(plan 2 Premium).
     * Expects: both saves are for subscription 7; the last saved row and the second answer name
     * Premium, effective 2026-12-31.
     */
    @Test
    void schedulePendingChange_secondRequest_replacesFirst() {
        Subscription onUltimate = subscriptionWithId(DEC_31);
        onUltimate.changePlan(ultimate());
        givenCurrent(onUltimate);
        lenient().when(pendingPlanChangeRepository.findById(7L)).thenReturn(Optional.empty());
        when(planRepository.findById(1L)).thenReturn(Optional.of(essential()));
        when(planRepository.findById(2L)).thenReturn(Optional.of(withId(premium(), 2L)));

        subscriptionService.schedulePendingChange(USER, 1L);
        PendingChangeResponse second = subscriptionService.schedulePendingChange(USER, 2L);

        ArgumentCaptor<PendingPlanChange> saved = ArgumentCaptor.forClass(PendingPlanChange.class);
        verify(pendingPlanChangeRepository, times(2)).save(saved.capture());
        assertEquals(Long.valueOf(7L), saved.getAllValues().get(0).getSubscriptionId());
        assertEquals(Long.valueOf(7L), saved.getAllValues().get(1).getSubscriptionId());
        assertEquals("Premium", saved.getAllValues().get(1).getNewPlan().getName());
        assertEquals(new PendingChangeResponse("Premium", DEC_31), second);
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): a downgrade needs a lower tier.
     * Sends: schedulePendingChange(user 42, plan 2 Premium) and (plan 3 Ultimate) with an ACTIVE
     * Premium subscription.
     * Expects: ApiException 400 "Choose a lower plan to schedule a downgrade" for both; nothing saved.
     */
    @Test
    void schedulePendingChange_equalOrHigherPlan_is400() {
        givenCurrent(subscriptionWithId(DEC_31));
        when(planRepository.findById(2L)).thenReturn(Optional.of(withId(premium(), 2L)));
        when(planRepository.findById(3L)).thenReturn(Optional.of(ultimate()));

        ApiException equal = assertThrows(ApiException.class, () -> subscriptionService.schedulePendingChange(USER, 2L));
        ApiException higher = assertThrows(ApiException.class, () -> subscriptionService.schedulePendingChange(USER, 3L));

        assertEquals(HttpStatus.BAD_REQUEST, equal.getStatus());
        assertEquals("Choose a lower plan to schedule a downgrade", equal.getMessage());
        assertEquals(HttpStatus.BAD_REQUEST, higher.getStatus());
        assertEquals("Choose a lower plan to schedule a downgrade", higher.getMessage());
        verify(pendingPlanChangeRepository, never()).save(any());
    }

    /**
     * Run 17, AC-4. EDGE CASE. Rule (SPEC-R2 7.5): a downgrade on a subscription that is not ACTIVE
     * is 409.
     * Sends: schedulePendingChange(user 42, plan 1) with a CANCELED subscription ending 2026-12-31.
     * Expects: ApiException 409 "Only an active subscription can change plan"; nothing saved.
     */
    @Test
    void schedulePendingChange_notActive_is409() {
        lenient().when(planRepository.findById(1L)).thenReturn(Optional.of(essential()));
        Subscription canceled = subscriptionWithId(DEC_31);
        canceled.cancel(NOW.minus(Duration.ofDays(1)));
        givenCurrent(canceled);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.schedulePendingChange(USER, 1L));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Only an active subscription can change plan", error.getMessage());
        verify(pendingPlanChangeRepository, never()).save(any());
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.5): "Keep my current plan" removes the pending change.
     * Sends: cancelPendingChange(user 42) with ACTIVE subscription 7 that has a pending change.
     * Expects: the pending change of subscription 7 is removed; no exception.
     */
    @Test
    void cancelPendingChange_existing_isRemoved() {
        givenCurrent(subscriptionWithId(DEC_31));
        givenPending(new PendingPlanChange(7L, essential(), DEC_31, NOW));

        subscriptionService.cancelPendingChange(USER);

        assertPendingRemoved(7L);
    }

    /**
     * Run 17, AC-3. EDGE CASE. Rule (SPEC-R2 7.5): with no pending change there is nothing to remove.
     * Sends: cancelPendingChange(user 42) with ACTIVE subscription 7 and no pending row.
     * Expects: ApiException 404 "No pending plan change"; nothing deleted.
     */
    @Test
    void cancelPendingChange_none_is404() {
        // lenient: whichever of the current subscription lookup or the lookups below is used.
        lenient().when(subscriptionRepository.findFirstByUserIdAndStatusInOrderByIdDesc(eq(42L), anyCollection()))
                .thenReturn(Optional.of(subscriptionWithId(DEC_31)));
        lenient().when(pendingPlanChangeRepository.findById(7L)).thenReturn(Optional.empty());
        lenient().when(pendingPlanChangeRepository.existsById(7L)).thenReturn(false);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.cancelPendingChange(USER));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("No pending plan change", error.getMessage());
        verify(pendingPlanChangeRepository, never()).deleteById(any());
        verify(pendingPlanChangeRepository, never()).delete(any());
    }

    /**
     * Run 17, AC-3. Rule (SPEC-R2 7.3, 7.5): cancelling the subscription removes any pending change.
     * Sends: cancel(user 42) with ACTIVE subscription 7 that has a pending change to Essential.
     * Expects: status CANCELED; the pending change of subscription 7 removed.
     */
    @Test
    void cancel_removesPendingChange() {
        Subscription active = subscriptionWithId(DEC_31);
        givenCurrent(active);
        givenPending(new PendingPlanChange(7L, essential(), DEC_31, NOW));

        subscriptionService.cancel(USER);

        assertEquals(SubscriptionStatus.CANCELED, active.getStatus());
        assertPendingRemoved(7L);
    }

    /**
     * Run 17. Rule (SPEC-R2 7.2): the current subscription shows its pending change.
     * Sends: getCurrentSubscription(user 42) with ACTIVE subscription 7 whose pending change is
     * Essential on 2026-12-31.
     * Expects: pendingChange = PendingChangeResponse("Essential", 2026-12-31).
     */
    @Test
    void current_includesPendingChange() {
        givenCurrent(subscriptionWithId(DEC_31));
        when(pendingPlanChangeRepository.findById(7L))
                .thenReturn(Optional.of(new PendingPlanChange(7L, essential(), DEC_31, NOW)));

        CurrentSubscriptionResponse current = subscriptionService.getCurrentSubscription(USER);

        assertEquals(new PendingChangeResponse("Essential", DEC_31), current.pendingChange());
    }

    /**
     * Run 17, AC-3 (idea.md "Done when" 3). Rule (SPEC-R2 7.4 step 2, 7.5): at renewal a pending
     * change is applied first, then the renewal is charged at the new plan's price, and the
     * pending row is removed.
     * Sends: processDue(NOW) with ACTIVE Premium monthly subscription 7 whose period ended
     * 2026-12-07T12:00Z (method OK) and a pending change to Essential.
     * Expects: plan Essential; one invoice RENEWAL PAID 9.99 EUR; status ACTIVE, period end
     * 2027-01-07T12:00Z; the pending change of subscription 7 removed.
     */
    @Test
    void processDue_pendingChange_appliedThenRenewedAtNewPrice() {
        Subscription due = subscriptionWithId(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(due);
        givenPending(new PendingPlanChange(7L, essential(), due.getPeriodEnd(), NOW));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        subscriptionService.processDue(NOW);

        assertEquals("Essential", due.getPlan().getName());
        Invoice invoice = onlySavedInvoice();
        assertEquals(Invoice.Kind.RENEWAL, invoice.getKind());
        assertEquals(Invoice.Outcome.PAID, invoice.getOutcome());
        assertEquals(0, new BigDecimal("9.99").compareTo(invoice.getAmount()), "amount " + invoice.getAmount());
        assertEquals("EUR", invoice.getCurrencyCode());
        assertEquals(SubscriptionStatus.ACTIVE, due.getStatus());
        assertEquals(Instant.parse("2027-01-07T12:00:00Z"), due.getPeriodEnd());
        assertPendingRemoved(7L);
    }

    /**
     * Run 17 review. Rule: if the renewal's save is refused (a user changed the subscription at
     * that moment, @Version), the scheduled downgrade is kept for the next run.
     * Sends: processDue(NOW) with due subscription 7 and a pending change to Essential; saving
     * the subscription throws ObjectOptimisticLockingFailureException.
     * Expects: no exception; the pending change is not deleted; no invoice is written.
     */
    @Test
    void processDue_pendingChange_keptWhenTheSaveIsRefused() {
        Subscription due = subscriptionWithId(Instant.parse("2026-12-07T12:00:00Z"));
        givenStored(due);
        givenPending(new PendingPlanChange(7L, essential(), due.getPeriodEnd(), NOW));
        when(subscriptionRepository.save(due)).thenThrow(new ObjectOptimisticLockingFailureException(Subscription.class, 7L));

        assertDoesNotThrow(() -> subscriptionService.processDue(NOW));

        verify(pendingPlanChangeRepository, never()).delete(any(PendingPlanChange.class));
        verify(pendingPlanChangeRepository, never()).deleteById(any());
        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    // ------------------------------------------------------------ run 17: helpers

    /**
     * The same service as {@link #setUp()} builds, but with a clock fixed at another moment (the
     * worked example of run 17 needs 2026-12-16T00:00Z, not {@link #NOW}).
     *
     * @param now the moment the clock always says
     * @return the service
     */
    private SubscriptionService serviceAt(Instant now) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        EntitlementService entitlementService = new EntitlementService(mock(CatalogClient.class),
                subscriptionRepository, planRepository, mock(PlaySessionRepository.class), clock, 180,
                mock(EntitlementOverrideRepository.class), mock(RegionCurrencyRepository.class));
        return new SubscriptionService(planRepository, regionCurrencyRepository, subscriptionRepository, clock,
                invoiceRepository, entitlementService, pendingPlanChangeRepository);
    }

    /**
     * Sets the database id of an entity that has no setter for it (MySQL would assign it).
     *
     * @param plan the plan
     * @param id   the id to give it
     * @return the same plan
     */
    private static Plan withId(Plan plan, long id) {
        ReflectionTestUtils.setField(plan, "id", id);
        return plan;
    }

    /** @return the seeded Essential plan, id 1, tier 1 */
    private static Plan essential() {
        return withId(new Plan("Essential", 1, 1, new BigDecimal("9.99"), new BigDecimal("99.99")), 1L);
    }

    /** @return the seeded Ultimate plan, id 3, tier 3 */
    private static Plan ultimate() {
        return withId(new Plan("Ultimate", 3, 4, new BigDecimal("19.99"), new BigDecimal("199.99")), 3L);
    }

    /**
     * @param periodEnd the period end
     * @return an ACTIVE Premium MONTHLY EUR subscription of user 42 with database id 7
     */
    private static Subscription subscriptionWithId(Instant periodEnd) {
        Subscription subscription = activeSubscription(periodEnd);
        ReflectionTestUtils.setField(subscription, "id", 7L);
        return subscription;
    }

    /**
     * Makes the pending-change table hold this row (lenient: the code may look it up by id, ask
     * whether it exists, or simply delete by id).
     *
     * @param pending the stored row
     */
    private void givenPending(PendingPlanChange pending) {
        lenient().when(pendingPlanChangeRepository.findById(pending.getSubscriptionId())).thenReturn(Optional.of(pending));
        lenient().when(pendingPlanChangeRepository.existsById(pending.getSubscriptionId())).thenReturn(true);
    }

    /**
     * Passes when the pending change of this subscription was removed, either with
     * {@code deleteById(id)} or with {@code delete(row)} for the row of that subscription.
     *
     * @param subscriptionId the subscription whose pending change must be gone
     */
    private void assertPendingRemoved(Long subscriptionId) {
        boolean removed = false;
        for (Invocation call : Mockito.mockingDetails(pendingPlanChangeRepository).getInvocations()) {
            String method = call.getMethod().getName();
            Object argument = null;
            if (call.getArguments().length == 1) {
                argument = call.getArguments()[0];
            }
            if ("deleteById".equals(method) && subscriptionId.equals(argument)) {
                removed = true;
            }
            if ("delete".equals(method) && argument instanceof PendingPlanChange row
                    && subscriptionId.equals(row.getSubscriptionId())) {
                removed = true;
            }
        }
        assertTrue(removed, "the pending change of subscription " + subscriptionId + " was not removed");
    }
}
