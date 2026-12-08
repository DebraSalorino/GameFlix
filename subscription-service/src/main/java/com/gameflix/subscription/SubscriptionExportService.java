package com.gameflix.subscription;

import com.gameflix.subscription.dto.ExportSession;
import com.gameflix.subscription.dto.ExportSubscription;
import com.gameflix.subscription.dto.InvoiceResponse;
import com.gameflix.subscription.dto.SubscriptionExportResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Subscription's part of a user's data export: every subscription, invoice and play session.
 *
 * <p>Where it sits: Auth's {@code DataExportService} → {@link SubscriptionExportController} (with
 * the user's own token) → <b>SubscriptionExportService</b> → the three repositories.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.6 and 7.9 ({@code GET /api/v1/me/export}).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class SubscriptionExportService {

    private final SubscriptionRepository subscriptionRepository;
    private final InvoiceRepository invoiceRepository;
    private final PlaySessionRepository playSessionRepository;

    /**
     * @param subscriptionRepository the subscriptions
     * @param invoiceRepository      the invoices
     * @param playSessionRepository  the play sessions
     */
    public SubscriptionExportService(SubscriptionRepository subscriptionRepository, InvoiceRepository invoiceRepository,
                                     PlaySessionRepository playSessionRepository) {
        this.subscriptionRepository = subscriptionRepository;
        this.invoiceRepository = invoiceRepository;
        this.playSessionRepository = playSessionRepository;
    }

    /**
     * @param user the caller, from the token
     * @return the caller's subscriptions, invoices and sessions
     */
    public SubscriptionExportResponse exportFor(CurrentUser user) {
        // SECURITY: every query is by the token's own user id; nobody else's rows can appear.
        List<ExportSubscription> subscriptions = new ArrayList<>();
        for (Subscription s : subscriptionRepository.findByUserIdOrderByIdDesc(user.userId())) {
            subscriptions.add(new ExportSubscription(s.getId(), s.getPlan().getName(), s.getBillingInterval().name(),
                    s.getStatus().name(), s.getCurrencyCode(), s.getCreatedAt(), s.getPeriodEnd(), s.getCanceledAt()));
        }
        List<InvoiceResponse> invoices = new ArrayList<>();
        for (Invoice invoice : invoiceRepository.findByUserIdOrderByCreatedAtDescIdDesc(user.userId())) {
            invoices.add(new InvoiceResponse(invoice.getId(), invoice.getKind().name(), invoice.getAmount(),
                    invoice.getCurrencyCode(), invoice.getOutcome().name(), invoice.getCreatedAt()));
        }
        List<ExportSession> sessions = new ArrayList<>();
        for (PlaySession session : playSessionRepository.findByUserIdOrderByStartedAtDesc(user.userId())) {
            sessions.add(new ExportSession(session.getId(), session.getGameId(), session.getGameTitle(),
                    session.getProfileId(), session.getDevice(), session.getStartedAt(), session.getLastSeenAt(),
                    session.getEndedAt()));
        }
        return new SubscriptionExportResponse(subscriptions, invoices, sessions);
    }
}
