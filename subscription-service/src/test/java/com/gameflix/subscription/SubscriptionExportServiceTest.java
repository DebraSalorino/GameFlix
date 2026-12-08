package com.gameflix.subscription;

import com.gameflix.subscription.dto.ExportSession;
import com.gameflix.subscription.dto.ExportSubscription;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.SubscriptionExportResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SubscriptionExportService}: the caller's subscriptions, invoices and play
 * sessions for the data export (run 23-data-export, spec.md AC-1; idea.md "Done when" 4;
 * docs/SPEC-R2.md section 7.9; REQ-DAT-001).
 *
 * <p>The three repositories are Mockito mocks. The tests prove that every row of the caller comes
 * back (expired and canceled subscriptions, ended sessions too), that the repositories are asked
 * only by the caller's user id, and that each field is copied across.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class SubscriptionExportServiceTest {

    // The caller.
    private static final Long USER_ID = 12L;
    private static final CurrentUser CALLER = new CurrentUser(USER_ID, "USER", "EU", null);

    private static final Instant T1 = Instant.parse("2026-09-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-10-01T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-11-01T10:00:00Z");

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private PlaySessionRepository playSessionRepository;

    private SubscriptionExportService subscriptionExportService;

    /** Builds the real service with the three mocks. */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        subscriptionExportService = new SubscriptionExportService(subscriptionRepository, invoiceRepository,
                playSessionRepository);
    }

    /**
     * Rule AC-1 (idea.md "Behavior" 1; spec.md contract "all states"): every subscription of the
     * caller is exported, an expired and a canceled one included, with every field copied.
     * Sends: exportFor(user 12); the repository holds a CANCELED Premium (annual, EUR) and an
     * EXPIRED Basic (monthly, EUR).
     * Expects: two ExportSubscription rows, in the repository's order, with planName, interval,
     * status, currency, createdAt, periodEnd and canceledAt as stored.
     */
    @Test
    void exportFor_returnsEverySubscriptionWithItsFields() {
        Subscription canceled = subscription(31L, "Premium", BillingInterval.ANNUAL, T2);
        canceled.activate(T3);
        canceled.cancel(T3);
        Subscription expired = subscription(30L, "Basic", BillingInterval.MONTHLY, T1);
        expired.activate(T2);
        expired.expire();
        when(subscriptionRepository.findByUserIdOrderByIdDesc(USER_ID)).thenReturn(List.of(canceled, expired));
        stubNoInvoicesNoSessions();

        SubscriptionExportResponse export = subscriptionExportService.exportFor(CALLER);

        assertEquals(2, export.subscriptions().size());
        assertEquals(new ExportSubscription(31L, "Premium", "ANNUAL", "CANCELED", "EUR", T2, T3, T3),
                export.subscriptions().get(0));
        assertEquals(new ExportSubscription(30L, "Basic", "MONTHLY", "EXPIRED", "EUR", T1, T2, null),
                export.subscriptions().get(1));
    }

    /**
     * Rule AC-1 (spec.md contract): the caller's invoices are exported in the same shape as
     * GET /api/v1/subscriptions/invoices.
     * Sends: exportFor(user 12); one PAID INITIAL invoice of 9.99 EUR.
     * Expects: one InvoiceResponse(77, INITIAL, 9.99, EUR, PAID, T1).
     */
    @Test
    void exportFor_returnsInvoices() {
        Subscription basic = subscription(30L, "Basic", BillingInterval.MONTHLY, T1);
        Invoice invoice = new Invoice(basic, USER_ID, Invoice.Kind.INITIAL, new BigDecimal("9.99"), "EUR",
                Invoice.Outcome.PAID, T1);
        ReflectionTestUtils.setField(invoice, "id", 77L);
        when(subscriptionRepository.findByUserIdOrderByIdDesc(USER_ID)).thenReturn(List.of(basic));
        when(invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID)).thenReturn(List.of(invoice));
        when(playSessionRepository.findByUserIdOrderByStartedAtDesc(USER_ID)).thenReturn(List.of());

        SubscriptionExportResponse export = subscriptionExportService.exportFor(CALLER);

        assertEquals(List.of(new InvoiceResponse(77L, "INITIAL", new BigDecimal("9.99"), "EUR", "PAID", T1)),
                export.invoices());
    }

    /**
     * Rule AC-1 (spec.md contract "sessions (ended ones too)"): ended and open sessions are both
     * exported, with every field copied.
     * Sends: exportFor(user 12); an open session (profile 40, game 3 "Frost Harbor", "web") and an
     * ended one (profile 41, game 9 "Night Drive", "tv").
     * Expects: two ExportSession rows; endedAt null for the open one and T2 for the ended one.
     */
    @Test
    void exportFor_returnsEndedAndOpenSessions() {
        PlaySession open = new PlaySession(USER_ID, 40L, 3L, "Frost Harbor", "web", T3);
        ReflectionTestUtils.setField(open, "id", 501L);
        PlaySession ended = new PlaySession(USER_ID, 41L, 9L, "Night Drive", "tv", T1);
        ReflectionTestUtils.setField(ended, "id", 500L);
        ended.end(T2, "STOPPED");
        when(subscriptionRepository.findByUserIdOrderByIdDesc(USER_ID)).thenReturn(List.of());
        when(invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID)).thenReturn(List.of());
        when(playSessionRepository.findByUserIdOrderByStartedAtDesc(USER_ID)).thenReturn(List.of(open, ended));

        SubscriptionExportResponse export = subscriptionExportService.exportFor(CALLER);

        assertEquals(2, export.sessions().size());
        assertEquals(new ExportSession(501L, 3L, "Frost Harbor", 40L, "web", T3, T3, null),
                export.sessions().get(0));
        assertEquals(new ExportSession(500L, 9L, "Night Drive", 41L, "tv", T1, T1, T2),
                export.sessions().get(1));
    }

    /**
     * Rule AC-1 (only the caller's rows): the repositories are asked only by the caller's user id
     * and by nothing else, so no other account's rows can come back.
     * Sends: exportFor(user 12); all three repositories empty.
     * Expects: three empty lists; exactly the three findBy...(12) calls, no other call.
     */
    @Test
    void exportFor_asksOnlyByTheCallersUserId() {
        when(subscriptionRepository.findByUserIdOrderByIdDesc(USER_ID)).thenReturn(List.of());
        stubNoInvoicesNoSessions();

        SubscriptionExportResponse export = subscriptionExportService.exportFor(CALLER);

        assertEquals(List.of(), export.subscriptions());
        assertEquals(List.of(), export.invoices());
        assertEquals(List.of(), export.sessions());
        verify(subscriptionRepository).findByUserIdOrderByIdDesc(USER_ID);
        verify(invoiceRepository).findByUserIdOrderByCreatedAtDescIdDesc(USER_ID);
        verify(playSessionRepository).findByUserIdOrderByStartedAtDesc(USER_ID);
        verifyNoMoreInteractions(subscriptionRepository, invoiceRepository, playSessionRepository);
    }

    // ------------------------------------------------------------------ helpers

    /** The invoice and session repositories return nothing. */
    private void stubNoInvoicesNoSessions() {
        when(invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(USER_ID)).thenReturn(List.of());
        when(playSessionRepository.findByUserIdOrderByStartedAtDesc(USER_ID)).thenReturn(List.of());
    }

    /**
     * A PENDING subscription of the caller in EUR with the given id and plan name.
     *
     * @param id        the subscription id
     * @param planName  the plan's name
     * @param interval  monthly or annual
     * @param createdAt when it was created
     * @return the subscription
     */
    private Subscription subscription(Long id, String planName, BillingInterval interval, Instant createdAt) {
        Plan plan = new Plan(planName, 1, 1, new BigDecimal("9.99"), new BigDecimal("99.99"));
        Subscription subscription = new Subscription(USER_ID, plan, interval, "EUR", T1, "2026-01", createdAt);
        ReflectionTestUtils.setField(subscription, "id", id);
        return subscription;
    }
}
