package com.gameflix.subscription;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one user's play sessions and entitlement overrides when Auth anonymizes a deleted account. Subscriptions and invoices are
 * kept (REQ-DAT-015): this class cannot even reach them.
 *
 * <p>Where it sits: Auth's {@code AccountDeletionService.anonymizeDue} → {@link InternalUserDataController}
 * (role SERVICE only) → <b>UserDataService</b> → the two repositories, {@link AuditService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 ({@code DELETE /api/v1/internal/users/{userId}/data}).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class UserDataService {

    private final PlaySessionRepository playSessionRepository;
    private final EntitlementOverrideRepository overrideRepository;
    private final AuditService auditService;

    /**
     * @param playSessionRepository sessions
     * @param overrideRepository overrides
     * @param auditService records the deletion
     */
    public UserDataService(PlaySessionRepository playSessionRepository, EntitlementOverrideRepository overrideRepository, AuditService auditService) {
        this.playSessionRepository = playSessionRepository;
        this.overrideRepository = overrideRepository;
        this.auditService = auditService;
    }

    /**
     * @param userId the user whose rows go
     */
    // @Transactional: both deletes and the audit row happen together, or none does.
    @Transactional
    public void deleteUserData(Long userId) {
        // SECURITY: every delete is by this user id only.
        int first = playSessionRepository.deleteByUser(userId);
        int second = overrideRepository.deleteByUser(userId);
        // The audit row holds counts only, no content.
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("sessions", first);
        after.put("overrides", second);
        auditService.record(new AuditActor(null, "SERVICE"), "USER_DATA_DELETED", "USER", String.valueOf(userId),
                AuditOutcome.SUCCESS, null, after);
    }
}
