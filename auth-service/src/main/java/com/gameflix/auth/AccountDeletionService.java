package com.gameflix.auth;

import com.gameflix.auth.dto.DeletionRequest;
import com.gameflix.auth.dto.DeletionResponse;
import com.gameflix.auth.dto.RecoveryRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Account deletion in three steps: the user asks (the account stops working and a recovery code
 * is shown once), may restore it with the code for 14 days, and afterwards the job anonymizes it
 * once Catalog and Subscription have deleted their rows.
 *
 * <p>Where it sits: {@link AccountDeletionController} → <b>AccountDeletionService</b> →
 * {@link UserRepository} and the other repositories, {@link SubscriptionClient} and
 * {@link CatalogClient}, {@link AuditService}. {@link AccountDeletionJob} calls
 * {@link #anonymizeDue} on a timer.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 (REQ-DAT-008 to 010, 012 to 015).
 */
// @Service: Spring creates one shared instance and gives it to the controller and the job.
@Service
public class AccountDeletionService {

    // A logger writes messages to the application log, tagged with this class's name.
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    // Letters and digits that cannot be confused when read aloud or typed (no I, L, O, 0, 1).
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    // A current subscription in one of these states must be canceled first (docs/SPEC-R2.md
    // section 4.6: only none, CANCELED or EXPIRED may proceed). PENDING, an unpaid checkout, is not
    // "current" (section 7.2) and has nothing to cancel, so it does not block (D-106).
    private static final Set<String> BLOCKING_STATUSES = Set.of("ACTIVE", "GRACE", "PAST_DUE");

    // One answer for every failed recovery, so a guess learns nothing.
    private static final String INVALID_CODE = "That recovery code is not valid";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final ProfileRepository profileRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final DataExportRepository dataExportRepository;
    private final RefreshTokenService refreshTokenService;
    private final CatalogClient catalogClient;
    private final SubscriptionClient subscriptionClient;
    private final TokenService tokenService;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration recoveryPeriod;

    /**
     * @param userRepository         the accounts
     * @param profileRepository      deleted at anonymization
     * @param refreshTokenRepository deleted at anonymization
     * @param dataExportRepository   deleted at anonymization
     * @param refreshTokenService    revokes every sign-in at a deletion request
     * @param catalogClient          deletes Catalog's rows at anonymization
     * @param subscriptionClient     checks the subscription, ends sessions, deletes its rows
     * @param tokenService           signs the SERVICE token the job needs
     * @param auditService           records request, recovery and anonymization
     * @param passwordEncoder        checks the password; hashes the unusable one
     * @param transactionTemplate    runs one account's anonymization as one transaction
     * @param clock                  the current moment
     * @param recoveryDays           gameflix.deletion.recovery-days (14)
     */
    public AccountDeletionService(UserRepository userRepository, ProfileRepository profileRepository,
                                  RefreshTokenRepository refreshTokenRepository,
                                  DataExportRepository dataExportRepository, RefreshTokenService refreshTokenService,
                                  CatalogClient catalogClient, SubscriptionClient subscriptionClient,
                                  TokenService tokenService, AuditService auditService,
                                  PasswordEncoder passwordEncoder, TransactionTemplate transactionTemplate,
                                  Clock clock, @Value("${gameflix.deletion.recovery-days:14}") int recoveryDays) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.dataExportRepository = dataExportRepository;
        this.refreshTokenService = refreshTokenService;
        this.catalogClient = catalogClient;
        this.subscriptionClient = subscriptionClient;
        this.tokenService = tokenService;
        this.auditService = auditService;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.recoveryPeriod = Duration.ofDays(recoveryDays);
    }

    /**
     * The user asks to delete their account.
     *
     * @param userId      the account (the token's subject)
     * @param accessToken the user's own token, for Subscription
     * @param request     the password and the username typed again
     * @return the recovery code (shown once) and how long it works
     * @throws RequestRefusedException     400 wrong password or username; 409 a subscription to cancel
     *                                     first, or the account is already being deleted
     * @throws DeletionUnavailableException 503 Subscription unreachable; nothing changed
     */
    // @Transactional: the status change, the revoked sign-ins and the audit row are saved together.
    @Transactional
    public DeletionResponse requestDeletion(Long userId, String accessToken, DeletionRequest request) {
        Instant now = clock.instant();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RequestRefusedException(HttpStatus.NOT_FOUND, "Account not found"));
        // An old access token of an account already being deleted (a double submit, say) must not
        // replace the recovery code the user was shown (run 24 review).
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "This account is already being deleted");
        }

        // 1. Prove it is really the owner, and that they mean this account.
        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "Password is incorrect");
        }
        if (!user.getUsername().equals(request.confirmUsername())) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, "The username does not match");
        }

        // 2. A plan that is still running, waiting for payment or unpaid must be canceled first.
        //    The export lists every subscription with its status (run 23).
        Map<String, Object> subscriptionPart;
        try {
            subscriptionPart = subscriptionClient.exportMyData(accessToken);
        } catch (ExportUnavailableException unreachable) {
            throw new DeletionUnavailableException(unreachable);
        }
        if (hasBlockingSubscription(subscriptionPart)) {
            throw new RequestRefusedException(HttpStatus.CONFLICT, "Cancel your subscription before deleting your account");
        }

        // 3. End every play session (Subscription unreachable → 503, nothing changed yet here).
        subscriptionClient.endAllSessions(accessToken);

        // 4. The account stops working; SECURITY: only the code's hash is stored.
        String recoveryCode = newRecoveryCode();
        user.requestDeletion(now, codeHash(recoveryCode));
        userRepository.save(user);
        // Every device is signed out (its refresh tokens stop working).
        refreshTokenService.revokeAllForUser(userId);

        Instant recoverableUntil = now.plus(recoveryPeriod);
        auditService.record(new AuditActor(userId, user.getRole().name()), "DELETION_REQUESTED", "USER",
                String.valueOf(userId), AuditOutcome.SUCCESS, Map.of("status", "ACTIVE"),
                Map.of("status", "PENDING_DELETION"));
        return new DeletionResponse(recoveryCode, recoverableUntil);
    }

    /**
     * Restores an account with its recovery code, within the recovery period.
     *
     * @param request the username and the code (case and hyphens do not matter)
     * @return "Your account has been restored. Sign in to continue."
     * @throws RequestRefusedException 400 "That recovery code is not valid" for anything else
     */
    @Transactional
    public String recover(RecoveryRequest request) {
        Instant now = clock.instant();
        Optional<User> found = userRepository.findByUsername(request.username());
        // SECURITY: unknown account, not pending, too late or wrong code: all the same answer.
        if (found.isEmpty() || found.get().getStatus() != AccountStatus.PENDING_DELETION) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, INVALID_CODE);
        }
        User user = found.get();
        boolean inTime = now.isBefore(user.getDeletionRequestedAt().plus(recoveryPeriod));
        // MessageDigest.isEqual compares in constant time, so the comparison's speed reveals nothing.
        boolean codeMatches = MessageDigest.isEqual(
                codeHash(request.recoveryCode()).getBytes(StandardCharsets.UTF_8),
                user.getRecoveryCodeHash().getBytes(StandardCharsets.UTF_8));
        if (!inTime || !codeMatches) {
            throw new RequestRefusedException(HttpStatus.BAD_REQUEST, INVALID_CODE);
        }

        user.restore();
        userRepository.save(user);
        auditService.record(new AuditActor(user.getId(), user.getRole().name()), "DELETION_RECOVERED", "USER",
                String.valueOf(user.getId()), AuditOutcome.SUCCESS, Map.of("status", "PENDING_DELETION"),
                Map.of("status", "ACTIVE"));
        return "Your account has been restored. Sign in to continue.";
    }

    /**
     * Anonymizes every account whose recovery period is over (called by {@link AccountDeletionJob}).
     * An account is anonymized only after Catalog and Subscription both deleted its rows; if either
     * fails, it stays PENDING_DELETION and is tried again next time.
     *
     * @param now the moment to judge against
     * @return how many accounts were anonymized
     */
    public int anonymizeDue(Instant now) {
        int anonymized = 0;
        List<User> due = userRepository.findByStatusAndDeletionRequestedAtLessThanEqual(
                AccountStatus.PENDING_DELETION, now.minus(recoveryPeriod));
        for (User user : due) {
            Long userId = user.getId();
            // Each account on its own: whatever goes wrong with one is logged (id and kind only) and
            // the others still run; that account is tried again next time (run 24 review).
            try {
                // 1. A 60-second SERVICE token for this user (no user is signed in, D-71).
                String serviceToken = tokenService.issueServiceToken(userId);
                // 2. An old access token can still have bought a plan after the deletion request.
                //    A renewing plan would keep charging an anonymized account: wait until an
                //    administrator cancels it (run 24 review; KNOWN_LIMITATIONS).
                if (subscriptionClient.hasRenewingSubscription(serviceToken, userId)) {
                    log.warn("Account {} stays pending deletion: it has a renewing subscription", userId);
                    continue;
                }
                // 3. The other services' rows, then this service's own rows and the account itself
                //    in one transaction.
                catalogClient.deleteUserData(serviceToken, userId);
                subscriptionClient.deleteUserData(serviceToken, userId);
                transactionTemplate.executeWithoutResult(status -> anonymize(user, now));
                anonymized++;
            } catch (RuntimeException notNow) {
                log.warn("Account {} stays pending deletion this time: {}", userId, notNow.getClass().getSimpleName());
            }
        }
        return anonymized;
    }

    /**
     * Deletes the account's profiles, refresh tokens and exports and anonymizes the row.
     *
     * @param user the account
     * @param now  the moment, for the audit row
     */
    private void anonymize(User user, Instant now) {
        Long userId = user.getId();
        profileRepository.deleteByUserId(userId);
        refreshTokenRepository.deleteByUserId(userId);
        dataExportRepository.deleteByUserId(userId);
        // SECURITY: the hash of 32 random bytes nobody ever sees, so no password matches it.
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        user.anonymize(passwordEncoder.encode(Base64.getEncoder().encodeToString(randomBytes)));
        userRepository.save(user);
        auditService.record(AuditActor.system(), "ACCOUNT_ANONYMIZED", "USER", String.valueOf(userId),
                AuditOutcome.SUCCESS, Map.of("status", "PENDING_DELETION"), Map.of("status", "ANONYMIZED"));
    }

    /**
     * @param subscriptionPart Subscription's export, {@code {"subscriptions":[{"status":...},...],...}}
     * @return true when any subscription is ACTIVE, GRACE, PAST_DUE or PENDING
     */
    private static boolean hasBlockingSubscription(Map<String, Object> subscriptionPart) {
        if (subscriptionPart == null || !(subscriptionPart.get("subscriptions") instanceof List<?> subscriptions)) {
            return false;
        }
        for (Object entry : subscriptions) {
            if (entry instanceof Map<?, ?> subscription && BLOCKING_STATUSES.contains(subscription.get("status"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return 20 random characters from {@link #CODE_ALPHABET} in four groups, "K7QPM-2M9XA-RT4NB-8HZWE"
     */
    private static String newRecoveryCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            if (i > 0 && i % 5 == 0) {
                code.append('-');
            }
            code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    /**
     * @param code a recovery code as typed
     * @return the SHA-256 hex of the code upper-cased without hyphens or spaces, so "k7qpm2m9xa..."
     *         and "K7QPM-2M9XA-..." give the same hash
     */
    private static String codeHash(String code) {
        String normalized = code.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        return RefreshTokenService.hash(normalized);
    }
}
