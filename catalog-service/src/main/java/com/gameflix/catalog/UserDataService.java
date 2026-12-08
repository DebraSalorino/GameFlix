package com.gameflix.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one user's favorites and play history when Auth anonymizes a deleted account.
 *
 * <p>Where it sits: Auth's {@code AccountDeletionService.anonymizeDue} → {@link InternalUserDataController}
 * (role SERVICE only) → <b>UserDataService</b> → the two repositories, {@link AuditService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 ({@code DELETE /api/v1/internal/users/{userId}/data}).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class UserDataService {

    private final FavoriteRepository favoriteRepository;
    private final PlayHistoryRepository playHistoryRepository;
    private final AuditService auditService;

    /**
     * @param favoriteRepository favorites
     * @param playHistoryRepository playHistory
     * @param auditService records the deletion
     */
    public UserDataService(FavoriteRepository favoriteRepository, PlayHistoryRepository playHistoryRepository, AuditService auditService) {
        this.favoriteRepository = favoriteRepository;
        this.playHistoryRepository = playHistoryRepository;
        this.auditService = auditService;
    }

    /**
     * @param userId the user whose rows go
     */
    // @Transactional: both deletes and the audit row happen together, or none does.
    @Transactional
    public void deleteUserData(Long userId) {
        // SECURITY: every delete is by this user id only.
        int first = favoriteRepository.deleteByUser(userId);
        int second = playHistoryRepository.deleteByUser(userId);
        // The audit row holds counts only, no content.
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("favorites", first);
        after.put("playHistory", second);
        auditService.record(new AuditActor(null, "SERVICE"), "USER_DATA_DELETED", "USER", String.valueOf(userId),
                AuditOutcome.SUCCESS, null, after);
    }
}
