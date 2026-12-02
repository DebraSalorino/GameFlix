package com.gameflix.subscription;

import com.gameflix.subscription.dto.CheckoutRequest;
import com.gameflix.subscription.dto.PaymentConfirmationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SubscriptionService} (docs/SPEC.md section 7, "Tests"; M-04, M-09):
 * checkout without the acknowledgement is refused; PAID activates and sets the period end;
 * DECLINED deletes; a second checkout while ACTIVE is 409.
 *
 * <p>The repositories are Mockito mocks and the clock is fixed; no MySQL is needed.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private static final CurrentUser USER = new CurrentUser(42L, "USER", "EU");

    @Mock
    private PlanRepository planRepository;

    @Mock
    private RegionCurrencyRepository regionCurrencyRepository;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    private SubscriptionService subscriptionService;

    /** Builds the real service with the mocks and a clock that always says {@link #NOW}. */
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        subscriptionService = new SubscriptionService(planRepository, regionCurrencyRepository,
                subscriptionRepository, fixedClock);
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
     * Rule: one active subscription per user.
     * Sends: checkout (acknowledged) while the user's ACTIVE subscription ends in 10 days.
     * Expects: ApiException 409 "You already have an active subscription"; nothing saved.
     */
    @Test
    void secondCheckoutWhileActive_is409() {
        Plan premium = premium();
        when(planRepository.findById(2L)).thenReturn(Optional.of(premium));
        Subscription active = pendingSubscription();
        active.activate(NOW.plus(Duration.ofDays(10)));
        when(subscriptionRepository.findFirstByUserIdAndStatusOrderByPeriodEndDesc(42L, SubscriptionStatus.ACTIVE))
                .thenReturn(Optional.of(active));
        CheckoutRequest request = new CheckoutRequest(2L, BillingInterval.MONTHLY, true);

        ApiException error = assertThrows(ApiException.class, () -> subscriptionService.checkout(USER, request));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("You already have an active subscription", error.getMessage());
        verify(subscriptionRepository, never()).save(any(Subscription.class));
    }

    // ------------------------------------------------------------------ helpers

    /** @return a PENDING MONTHLY Premium subscription of user 42, created at NOW */
    private static Subscription pendingSubscription() {
        return new Subscription(42L, premium(), BillingInterval.MONTHLY, "EUR", NOW, "2026-12", NOW);
    }

    /** @return the seeded Premium plan */
    private static Plan premium() {
        return new Plan("Premium", 2, 2, new BigDecimal("14.99"), new BigDecimal("149.99"));
    }
}
