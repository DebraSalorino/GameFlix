package com.gameflix.auth;

import com.gameflix.auth.dto.ExportCreatedResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A user's data export: collect everything the three services hold about the account into one
 * JSON document, and hand it out once through a secret link.
 *
 * <p>Where it sits: {@link DataExportController} → <b>DataExportService</b> → {@link UserRepository},
 * {@link ProfileRepository}, {@link CatalogClient} and {@link SubscriptionClient} (each with the
 * user's own token), {@link DataExportRepository}, {@link AuditService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 (REQ-DAT-001 to 003, 005 to 007).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class DataExportService {

    // How long a download link works (docs/SPEC-R2.md section 4.6).
    private static final Duration LINK_LIFETIME = Duration.ofDays(7);

    // The message for a link that cannot be used, whatever the reason (used, expired or unknown).
    private static final String GONE_MESSAGE = "This download link has expired or was already used";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final ProfileRepository profileRepository;
    private final DataExportRepository dataExportRepository;
    private final CatalogClient catalogClient;
    private final SubscriptionClient subscriptionClient;
    private final AuditService auditService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * @param userRepository       the account
     * @param profileRepository    its profiles
     * @param dataExportRepository the stored exports
     * @param catalogClient        Catalog's part
     * @param subscriptionClient   Subscription's part
     * @param auditService         records requests and downloads
     * @param jsonMapper           turns the document into JSON text
     * @param clock                creation and expiry times
     */
    public DataExportService(UserRepository userRepository, ProfileRepository profileRepository,
                             DataExportRepository dataExportRepository, CatalogClient catalogClient,
                             SubscriptionClient subscriptionClient, AuditService auditService, JsonMapper jsonMapper,
                             Clock clock) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.dataExportRepository = dataExportRepository;
        this.catalogClient = catalogClient;
        this.subscriptionClient = subscriptionClient;
        this.auditService = auditService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * Collects the account's data and stores it behind a new single-use link.
     *
     * @param userId      the account (the token's subject)
     * @param accessToken the user's own token, forwarded to Catalog and Subscription
     * @return the export's id, the raw download token (shown once) and its expiry
     * @throws ExportUnavailableException 503 if Catalog or Subscription cannot give its part
     */
    // @Transactional: the export row and its audit row are saved together, or neither is (run 23
    // review). The two service calls happen inside it too, so a database connection is held for
    // their few seconds; exports are rare (TECH_DEBT).
    @Transactional
    public ExportCreatedResponse createExport(Long userId, String accessToken) {
        Instant now = clock.instant();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RequestRefusedException(HttpStatus.NOT_FOUND, "Account not found"));

        // 1. The other services first: if either fails, nothing is stored (idea.md).
        Map<String, Object> catalogPart = catalogClient.exportMyData(accessToken);
        Map<String, Object> subscriptionPart = subscriptionClient.exportMyData(accessToken);

        // 2. The document, with exactly five keys. SECURITY: the account part is built field by
        //    field, so the password hash, the row version and the lock fields can never slip in.
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("account", accountPart(user));
        document.put("profiles", profilesPart(userId));
        document.put("consent", consentPart(user));
        document.put("catalog", catalogPart);
        document.put("subscription", subscriptionPart);
        String payload = jsonMapper.writeValueAsString(document);

        // 3. SECURITY: 32 random bytes as Base64URL (43 characters); only the hash is stored.
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        Instant expiresAt = now.plus(LINK_LIFETIME);
        DataExport saved = dataExportRepository.save(new DataExport(userId, RefreshTokenService.hash(rawToken),
                payload, now, expiresAt));

        // 4. Audit: who asked, which export (never the token).
        auditService.record(new AuditActor(userId, user.getRole().name()), "EXPORT_REQUESTED", "DATA_EXPORT",
                String.valueOf(saved.getId()), AuditOutcome.SUCCESS, null, Map.of("expiresAt", expiresAt.toString()));
        return new ExportCreatedResponse(saved.getId(), rawToken, expiresAt);
    }

    /**
     * Hands out an export once.
     *
     * @param rawToken the token from the download link
     * @return the document as JSON text
     * @throws RequestRefusedException 410 "This download link has expired or was already used"
     */
    // @Transactional: the locked read, "used" and the audit row happen together.
    @Transactional
    public String download(String rawToken) {
        Instant now = clock.instant();
        Optional<DataExport> found = dataExportRepository.findWithLockByTokenHash(RefreshTokenService.hash(rawToken));
        // SECURITY: one answer for unknown, used and expired, so a guess learns nothing.
        if (found.isEmpty() || found.get().getUsedAt() != null || !found.get().getExpiresAt().isAfter(now)) {
            throw new RequestRefusedException(HttpStatus.GONE, GONE_MESSAGE);
        }
        DataExport export = found.get();
        export.markUsed(now);
        dataExportRepository.save(export);
        // The download needs no sign-in; the export's owner is recorded as the actor.
        auditService.record(new AuditActor(export.getUserId(), "USER"), "EXPORT_DOWNLOADED", "DATA_EXPORT",
                String.valueOf(export.getId()), AuditOutcome.SUCCESS, null, null);
        return export.getPayload();
    }

    /**
     * @param user the account
     * @return the account fields a user may see about themselves
     */
    private static Map<String, Object> accountPart(User user) {
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("userId", user.getId());
        account.put("username", user.getUsername());
        account.put("email", user.getEmail());
        account.put("region", user.getRegion());
        account.put("role", user.getRole().name());
        account.put("createdAt", user.getCreatedAt());
        return account;
    }

    /**
     * @param userId the account
     * @return its profiles, oldest first
     */
    private List<Map<String, Object>> profilesPart(Long userId) {
        List<Map<String, Object>> profiles = new ArrayList<>();
        for (Profile profile : profileRepository.findByUserIdOrderByIdAsc(userId)) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("profileId", profile.getId());
            entry.put("name", profile.getName());
            entry.put("avatarId", profile.getAvatarId());
            entry.put("createdAt", profile.getCreatedAt());
            profiles.add(entry);
        }
        return profiles;
    }

    /**
     * @param user the account
     * @return the marketing-consent record (docs/SPEC-R2.md section 4.5)
     */
    private static Map<String, Object> consentPart(User user) {
        // LinkedHashMap, not Map.of: the dates may be null.
        Map<String, Object> consent = new LinkedHashMap<>();
        consent.put("marketingConsent", user.hasMarketingConsent());
        consent.put("grantedAt", user.getMarketingConsentAt());
        consent.put("policyVersion", user.getMarketingConsentPolicyVersion());
        consent.put("withdrawnAt", user.getMarketingConsentWithdrawnAt());
        return consent;
    }
}
