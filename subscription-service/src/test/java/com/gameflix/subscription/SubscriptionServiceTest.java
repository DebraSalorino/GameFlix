package com.gameflix.subscription;

import java.util.Set;
import java.util.HashSet;
import java.util.Collection;
import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SubscriptionService} (docs/SPEC.md section 7, "Tests"; M-04, M-09):
 * checkout without the acknowledgement is refused; PAID activates and sets the period end;
 * DECLINED deletes; a second checkout while ACTIVE is 409. Run 15 (subscription states): the
 * INITIAL invoice, the richer current subscription, cancellation and the invoice list.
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

    private SubscriptionService subscriptionService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        // Run 15 fixture change: the constructor gains InvoiceRepository and EntitlementService,
        // last and in that order. The EntitlementService is real, so grantsAccess (rule E-3)
        // decides hasAccess; its Catalog client and session repository are never used here.
        EntitlementService entitlementService = new EntitlementService(mock(CatalogClient.class),
                subscriptionRepository, planRepository, mock(PlaySessionRepository.class), fixedClock, 180);
        subscriptionService = new SubscriptionService(planRepository, regionCurrencyRepository,
                subscriptionRepository, fixedClock, invoiceRepository, entitlementService);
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
}
