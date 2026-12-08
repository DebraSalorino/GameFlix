package com.gameflix.auth;

import com.gameflix.auth.dto.AdminAccountResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Account administration: search, look at one account, change its region, unlock it.
 *
 * <p>Where it sits: {@link AdminAccountController} (ADMIN only, rule E-7) → <b>AdminAccountService</b>
 * → {@link UserRepository}, {@link ProfileRepository}, {@link AuditService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.7 (REQ-ADM-004 to 006, 018, 020).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class AdminAccountService {

    private final UserRepository userRepository;
    private final ProfileRepository profileRepository;
    private final AuditService auditService;
    private final Clock clock;

    /**
     * @param userRepository    the accounts
     * @param profileRepository counts each account's profiles
     * @param auditService      records every change
     * @param clock             decides whether a lock is still running
     */
    public AdminAccountService(UserRepository userRepository, ProfileRepository profileRepository,
                               AuditService auditService, Clock clock) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    /**
     * Accounts whose username or email contains the text.
     *
     * @param query the text, at least 2 characters after trimming
     * @return up to 20 accounts, oldest first
     * @throws RequestRefusedException 400 "Enter at least 2 characters"
     */
    public List<AdminAccountResponse> search(String query) {
        // A one-letter search would match almost everyone.
        if (query == null || query.trim().length() < 2) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "Enter at least 2 characters");
        }
        String text = query.trim();
        List<AdminAccountResponse> result = new ArrayList<>();
        for (User user : userRepository.findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc(text, text)) {
            result.add(toResponse(user));
        }
        return result;
    }

    /**
     * @param userId the account
     * @return the account
     * @throws RequestRefusedException 404 "Account not found"
     */
    public AdminAccountResponse getAccount(Long userId) {
        return toResponse(findUser(userId));
    }

    /**
     * Changes an account's region. The tokens already issued keep the old one; the next sign-in or
     * refresh reads the stored account and carries the new one.
     *
     * @param adminId the administrator
     * @param userId  the account
     * @param region  US, EU or UK
     * @return the account afterwards
     * @throws RequestRefusedException 404 "Account not found"
     */
    // @Transactional: the change and its audit row are saved together, or neither is.
    @Transactional
    public AdminAccountResponse changeRegion(Long adminId, Long userId, String region) {
        User user = findUser(userId);
        String oldRegion = user.getRegion();
        // Nothing to change, nothing to audit.
        if (oldRegion.equals(region)) {
            return toResponse(user);
        }
        user.changeRegion(region);
        userRepository.save(user);
        auditService.record(new AuditActor(adminId, "ADMIN"), "ACCOUNT_REGION_CHANGED", "USER",
                String.valueOf(userId), AuditOutcome.SUCCESS, Map.of("region", oldRegion), Map.of("region", region));
        return toResponse(user);
    }

    /**
     * Unlocks an account at once and forgets its failed sign-ins.
     *
     * @param adminId the administrator
     * @param userId  the account
     * @throws RequestRefusedException 404 "Account not found"
     */
    @Transactional
    public void unlock(Long adminId, Long userId) {
        User user = findUser(userId);
        // Nothing to clear (no lock, no failures): nothing to change or audit, as for the region.
        if (user.getLockedUntil() == null && user.getFailedLoginCount() == 0) {
            return;
        }
        // HashMap, not Map.of: Map.of does not allow the null of "no lock".
        Map<String, Object> before = new HashMap<>();
        String oldLock = null;
        if (user.getLockedUntil() != null) {
            oldLock = user.getLockedUntil().toString();
        }
        before.put("lockedUntil", oldLock);
        before.put("failedLoginCount", user.getFailedLoginCount());
        Map<String, Object> after = new HashMap<>();
        after.put("lockedUntil", null);
        after.put("failedLoginCount", 0);

        user.unlock();
        userRepository.save(user);
        auditService.record(new AuditActor(adminId, "ADMIN"), "ACCOUNT_UNLOCKED", "USER", String.valueOf(userId),
                AuditOutcome.SUCCESS, before, after);
    }

    /**
     * @param userId an account's id
     * @return the account
     * @throws RequestRefusedException 404 "Account not found"
     */
    private User findUser(Long userId) {
        Optional<User> found = userRepository.findById(userId);
        if (found.isEmpty()) {
            throw new RequestRefusedException(HttpStatus.NOT_FOUND, "Account not found");
        }
        return found.get();
    }

    /**
     * @param user an account
     * @return what the administrator sees: PENDING_DELETION or ANONYMIZED as stored; otherwise
     *         LOCKED while the lock lasts, else ACTIVE
     */
    private AdminAccountResponse toResponse(User user) {
        Instant now = clock.instant();
        // A deleted account shows its stored status (run 24); an account in use is LOCKED or ACTIVE.
        String status = user.getStatus().name();
        if (user.getStatus() == AccountStatus.ACTIVE && user.getLockedUntil() != null
                && user.getLockedUntil().isAfter(now)) {
            status = "LOCKED";
        }
        return new AdminAccountResponse(user.getId(), user.getUsername(), user.getEmail(), user.getRegion(),
                user.getRole().name(), status, profileRepository.countByUserId(user.getId()), user.getLockedUntil(),
                user.getCreatedAt());
    }
}
