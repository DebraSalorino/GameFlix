package com.gameflix.subscription;

import com.gameflix.subscription.dto.AdminSubscriptionView;
import com.gameflix.subscription.dto.CurrentSubscriptionResponse;
import com.gameflix.subscription.dto.OverrideRequest;
import com.gameflix.subscription.dto.OverrideResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an administrator can see and do with one account's subscription: look at it, cancel it,
 * and grant entitlement overrides. No method changes a price, a payment outcome or a billing date
 * (REQ-ADM-023).
 *
 * <p>Where it sits: {@link AdminSubscriptionController} (ADMIN only, rule E-7) →
 * <b>AdminSubscriptionService</b> → {@link SubscriptionService} and {@link EntitlementService}
 * (the same rules users get), {@link EntitlementOverrideRepository}, {@link AuditService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 7.9 (REQ-ADM-004, 017 to 019, 021 to 023).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class AdminSubscriptionService {

    private final SubscriptionService subscriptionService;
    private final EntitlementService entitlementService;
    private final EntitlementOverrideRepository overrideRepository;
    private final AuditService auditService;
    private final Clock clock;

    /**
     * @param subscriptionService the subscription rules (current, invoices, cancel)
     * @param entitlementService  the session rules (active sessions)
     * @param overrideRepository  the overrides
     * @param auditService        records every change
     * @param clock               decides whether an expiry is in the future
     */
    public AdminSubscriptionService(SubscriptionService subscriptionService, EntitlementService entitlementService,
                                    EntitlementOverrideRepository overrideRepository, AuditService auditService,
                                    Clock clock) {
        this.subscriptionService = subscriptionService;
        this.entitlementService = entitlementService;
        this.overrideRepository = overrideRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    /**
     * One account's subscription, invoices, active sessions and overrides.
     *
     * @param userId the account
     * @return the view; its subscription is null when the account has none
     */
    public AdminSubscriptionView getAccountView(Long userId) {
        CurrentUser account = asAccount(userId);
        CurrentSubscriptionResponse current = null;
        try {
            current = subscriptionService.getCurrentSubscription(account);
        } catch (ApiException noSubscription) {
            // 404 "No active subscription" is a normal answer here, not an error.
            if (noSubscription.getStatus() != HttpStatus.NOT_FOUND) {
                throw noSubscription;
            }
        }
        return new AdminSubscriptionView(current, subscriptionService.listInvoices(account),
                entitlementService.listActiveSessions(account), listOverrides(userId));
    }

    /**
     * Cancels an account's subscription with the same rule as the user's own cancel
     * (docs/SPEC-R2.md section 7.3): ACTIVE becomes CANCELED, access continues to the period end.
     *
     * @param admin  the administrator
     * @param userId the account
     * @return the canceled subscription
     * @throws ApiException 409 "Only an active subscription can be canceled"
     */
    // @Transactional: the cancel and its audit row are saved together, or neither is.
    @Transactional
    public CurrentSubscriptionResponse cancel(CurrentUser admin, Long userId) {
        // The user's own rule, applied to the account (409 when it is not ACTIVE).
        CurrentSubscriptionResponse canceled = subscriptionService.cancel(asAccount(userId));
        // Record who did it: the administrator, not the account's owner.
        auditService.record(new AuditActor(admin.userId(), admin.role()), "SUBSCRIPTION_CANCELED", "SUBSCRIPTION",
                String.valueOf(canceled.subscriptionId()), AuditOutcome.SUCCESS, Map.of("status", "ACTIVE"),
                Map.of("status", canceled.status()));
        return canceled;
    }

    /**
     * Lets one user play one game until a moment, whatever the plan (docs/SPEC-R2.md section 7.5).
     *
     * @param admin   the administrator
     * @param request user, game, reason and expiry
     * @return the new override
     * @throws ApiException 400 "The override must expire in the future"
     */
    @Transactional
    public OverrideResponse createOverride(CurrentUser admin, OverrideRequest request) {
        Instant now = clock.instant();
        // An override that is already over would never count.
        if (!request.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The override must expire in the future");
        }
        // SECURITY: createdBy is the administrator from the verified token, never from the body.
        // The user and game ids are not checked here (Subscription does not call Auth or Catalog
        // for this, rule E-1); the administrator's page checks the account first (run 21 review).
        EntitlementOverride saved = overrideRepository.save(new EntitlementOverride(request.userId(),
                request.gameId(), request.reason(), request.expiresAt(), admin.userId(), now));
        // The audit row: what was granted, to whom, until when.
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("userId", request.userId());
        after.put("gameId", request.gameId());
        after.put("reason", request.reason());
        after.put("expiresAt", request.expiresAt().toString());
        auditService.record(new AuditActor(admin.userId(), admin.role()), "OVERRIDE_CREATED", "OVERRIDE",
                String.valueOf(saved.getId()), AuditOutcome.SUCCESS, null, after);
        return toResponse(saved);
    }

    /**
     * @param userId the user
     * @return every override of that user, newest first
     */
    public List<OverrideResponse> listOverrides(Long userId) {
        List<OverrideResponse> result = new ArrayList<>();
        for (EntitlementOverride override : overrideRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId)) {
            result.add(toResponse(override));
        }
        return result;
    }

    /**
     * The account as the user-facing methods expect their caller: they only read its id.
     *
     * @param userId the account
     * @return a USER with that id
     */
    private static CurrentUser asAccount(Long userId) {
        return new CurrentUser(userId, "USER", null, null);
    }

    /**
     * @param override a stored override
     * @return its response
     */
    private static OverrideResponse toResponse(EntitlementOverride override) {
        return new OverrideResponse(override.getId(), override.getUserId(), override.getGameId(),
                override.getReason(), override.getExpiresAt(), override.getCreatedBy(), override.getCreatedAt());
    }
}
