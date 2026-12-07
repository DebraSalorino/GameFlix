package com.gameflix.auth;

import com.gameflix.auth.dto.MarketingConsentResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * A signed-in user's own security and privacy settings: changing the password and giving or
 * withdrawing marketing consent.
 *
 * <p>Where it sits: {@link AccountSettingsController} → <b>AccountSettingsService</b> →
 * {@link UserRepository} (and {@link RefreshTokenService}, {@link AuditService}) → database.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.3 (password change: REQ-ACC-029, 031) and 4.5 (marketing
 * consent: REQ-DAT-016 to 019, REQ-CMP-004 to 006). GameFlix sends no marketing email at all, so a
 * withdrawal takes effect at once and REQ-DAT-019 holds by construction.
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class AccountSettingsService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuditService auditService;
    private final Clock clock;

    /**
     * @param userRepository      reads and writes users
     * @param passwordEncoder     bcrypt, to check the current and hash the new password
     * @param refreshTokenService signs the account out everywhere after a password change
     * @param auditService        records PASSWORD_CHANGED and the consent changes
     * @param clock               the time source (fixed in tests)
     */
    public AccountSettingsService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                                  RefreshTokenService refreshTokenService, AuditService auditService, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.auditService = auditService;
        this.clock = clock;
    }

    /**
     * Changes the password after checking the current one, then signs the account out of every
     * device by revoking all its refresh tokens.
     *
     * @param userId          the signed-in user (from the token)
     * @param currentPassword the password now in use
     * @param newPassword     the new password (already validated: 12 to 64 characters)
     * @throws CurrentPasswordIncorrectException if the current password is wrong (→ 400)
     */
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = loadUser(userId);

        // SECURITY: the current password must be known; one bcrypt comparison.
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new CurrentPasswordIncorrectException();
        }

        // SECURITY: store only the new bcrypt hash.
        user.changePasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        // SECURITY: every refresh token stops working, so every device must sign in again with the
        // new password (access tokens still last up to 15 minutes, ADR-006).
        refreshTokenService.revokeAllForUser(userId);

        // Audit without any password or hash in the record.
        auditService.record(new AuditActor(userId, user.getRole().name()), "PASSWORD_CHANGED", "USER",
                String.valueOf(userId), AuditOutcome.SUCCESS, null, null);
    }

    /**
     * Gives or withdraws marketing consent; a withdrawal takes effect at once (REQ-DAT-018).
     *
     * @param userId    the signed-in user (from the token)
     * @param actorRole the caller's role, for the audit row
     * @param granted   true to agree, false to withdraw
     * @return the new state, when it changed, and the policy version
     */
    public MarketingConsentResponse setMarketingConsent(Long userId, String actorRole, boolean granted) {
        User user = loadUser(userId);
        Instant now = clock.instant();

        // Record the change and choose the audit action.
        String action;
        if (granted) {
            user.grantMarketingConsent(now, AuthService.MARKETING_POLICY_VERSION);
            action = "CONSENT_GRANTED";
        } else {
            user.withdrawMarketingConsent(now);
            action = "CONSENT_WITHDRAWN";
        }
        userRepository.save(user);

        auditService.record(new AuditActor(userId, actorRole), action, "USER", String.valueOf(userId),
                AuditOutcome.SUCCESS, null, Map.of("granted", granted));
        // The response names the policy wording in force, also after a withdrawal (SPEC-R2 4.5).
        return new MarketingConsentResponse(granted, now, AuthService.MARKETING_POLICY_VERSION);
    }

    /**
     * @param userId the id from a verified token
     * @return the account
     * @throws IllegalStateException if it does not exist (tokens are only issued for existing users)
     */
    private User loadUser(Long userId) {
        Optional<User> found = userRepository.findById(userId);
        if (found.isEmpty()) {
            throw new IllegalStateException("The signed-in account no longer exists");
        }
        return found.get();
    }
}
