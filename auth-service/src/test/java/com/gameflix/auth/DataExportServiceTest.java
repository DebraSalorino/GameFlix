package com.gameflix.auth;

import com.gameflix.auth.dto.ExportCreatedResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link DataExportService}: building, storing and downloading a data export
 * (run 23-data-export, spec.md AC-2 to AC-4; idea.md "Done when" 2 and 3; docs/SPEC-R2.md
 * section 4.6; REQ-DAT-001 to 003, 005 to 007).
 *
 * <p>Where it sits: no Spring and no database. The repositories, the two service clients and
 * {@link AuditService} are Mockito mocks; the JSON mapper is a real one (the same
 * {@code tools.jackson} {@link JsonMapper} that {@link AuditService} uses), so the tests read the
 * exact text that would be stored. The clock is fixed at {@link #NOW}.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
// @MockitoSettings(LENIENT): setUp prepares the account, its profile and both clients for every
// test; the download tests never ask for them, and lenient means an unused answer is not an error.
@MockitoSettings(strictness = Strictness.LENIENT)
class DataExportServiceTest {

    // The fixed "now" of every test.
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    // The account of idea.md and the actor its audit rows must name.
    private static final Long USER_ID = 12L;
    private static final AuditActor USER_ACTOR = new AuditActor(USER_ID, "USER");

    // The user's own access token, passed on to Catalog and Subscription.
    private static final String ACCESS_TOKEN = "user-access-token";

    // A stored password hash: it must never appear in the export.
    private static final String PASSWORD_HASH = "$2a$10$abcdefghijklmnopqrstuuSECRETHASHVALUE";

    // The id the mocked repository gives a saved export.
    private static final Long EXPORT_ID = 7L;

    // The fixed refusal of an expired, used or unknown link (spec.md contract).
    private static final String GONE_MESSAGE = "This download link has expired or was already used";

    // What the two mocked services answer.
    private static final Map<String, Object> CATALOG_PART = Map.of("favorites", List.of(), "playHistory", List.of());
    private static final Map<String, Object> SUBSCRIPTION_PART =
            Map.of("subscriptions", List.of(), "invoices", List.of(), "sessions", List.of());

    // @Mock: Mockito builds a stand-in that returns only what each test tells it to.
    @Mock
    private UserRepository userRepository;

    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private DataExportRepository dataExportRepository;

    @Mock
    private CatalogClient catalogClient;

    @Mock
    private SubscriptionClient subscriptionClient;

    @Mock
    private AuditService auditService;

    // A real mapper, so the stored JSON text can be read back and searched.
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private DataExportService dataExportService;

    /**
     * Builds the service with the mocks, the real mapper and a clock that always says
     * {@link #NOW}. The account has one profile and has given marketing consent; both services
     * answer; save gives the export id 7.
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        dataExportService = new DataExportService(userRepository, profileRepository, dataExportRepository,
                catalogClient, subscriptionClient, auditService, jsonMapper, fixedClock);

        User user = new User("debra_s", "debra@example.com", PASSWORD_HASH, "US", Role.USER);
        ReflectionTestUtils.setField(user, "id", USER_ID);
        ReflectionTestUtils.setField(user, "createdAt", Instant.parse("2026-09-01T10:00:00Z"));
        user.grantMarketingConsent(Instant.parse("2026-09-02T10:00:00Z"), "2026-12");
        // Either way of loading the account works for these tests.
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));

        Profile profile = new Profile(USER_ID, "debra_s", "avatar-1", Instant.parse("2026-09-01T10:00:00Z"));
        ReflectionTestUtils.setField(profile, "id", 40L);
        when(profileRepository.findByUserIdOrderByIdAsc(USER_ID)).thenReturn(List.of(profile));

        when(catalogClient.exportMyData(ACCESS_TOKEN)).thenReturn(CATALOG_PART);
        when(subscriptionClient.exportMyData(ACCESS_TOKEN)).thenReturn(SUBSCRIPTION_PART);

        when(dataExportRepository.save(any(DataExport.class))).thenAnswer(call -> {
            DataExport saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", EXPORT_ID);
            return saved;
        });
    }

    // ------------------------------------------------------------------ createExport: the document

    /**
     * Rule AC-2 (idea.md "Behavior" 1; "Done when" 2): the stored document has exactly the five
     * keys account, profiles, consent, catalog and subscription, filled from the account and the
     * two services, which both receive the user's own token.
     * Sends: createExport(12, "user-access-token").
     * Expects: one save; its payload parses to an object with exactly the five keys; account has
     * the username and email; one profile "debra_s"; consent policyVersion "2026-12"; catalog and
     * subscription equal the services' answers.
     */
    // @SuppressWarnings("unchecked"): the parsed JSON is read as plain maps and lists.
    @SuppressWarnings("unchecked")
    @Test
    void createExport_storesDocumentWithExactlyFiveKeys() {
        dataExportService.createExport(USER_ID, ACCESS_TOKEN);

        Map<String, Object> document = jsonMapper.readValue(savedExport().getPayload(), Map.class);
        assertEquals(Set.of("account", "profiles", "consent", "catalog", "subscription"), document.keySet());

        Map<String, Object> account = (Map<String, Object>) document.get("account");
        assertEquals("debra_s", account.get("username"));
        assertEquals("debra@example.com", account.get("email"));
        assertEquals("US", account.get("region"));

        List<Object> profiles = (List<Object>) document.get("profiles");
        assertEquals(1, profiles.size());
        Map<String, Object> profile = (Map<String, Object>) profiles.get(0);
        assertEquals("debra_s", profile.get("name"));
        assertEquals("avatar-1", profile.get("avatarId"));

        Map<String, Object> consent = (Map<String, Object>) document.get("consent");
        assertEquals("2026-12", consent.get("policyVersion"));

        assertEquals(CATALOG_PART, document.get("catalog"));
        assertEquals(SUBSCRIPTION_PART, document.get("subscription"));
        verify(catalogClient).exportMyData(ACCESS_TOKEN);
        verify(subscriptionClient).exportMyData(ACCESS_TOKEN);
    }

    /**
     * Rule AC-2 (idea.md "Done when" 3; Constraints: never a password hash): the serialized
     * document contains no "password" text at all, not the hash itself, and none of the
     * version or lock fields of the account row.
     * Sends: createExport(12, "user-access-token") for an account with a stored password hash.
     * Expects: the payload text contains neither "password" nor the hash, nor "version"
     * (lower case: the key "policyVersion" is allowed), nor "lockedUntil" or "failedLogin".
     */
    @Test
    void createExport_payloadHasNoPasswordVersionOrLockFields() {
        dataExportService.createExport(USER_ID, ACCESS_TOKEN);

        String payload = savedExport().getPayload();
        assertFalse(payload.toLowerCase().contains("password"), "the export must not mention a password");
        assertFalse(payload.contains(PASSWORD_HASH), "the export must not contain the password hash");
        assertFalse(payload.contains("version"), "the export must not contain the row's version field");
        assertFalse(payload.contains("lockedUntil"), "the export must not contain lock fields");
        assertFalse(payload.contains("failedLogin"), "the export must not contain lock fields");
    }

    // ------------------------------------------------------------------ createExport: failures

    /**
     * Rule AC-2 (idea.md "Behavior", failure cases): Catalog cannot answer → nothing is stored.
     * Sends: createExport with the Catalog client throwing ExportUnavailableException.
     * Expects: ExportUnavailableException; no save; no audit row.
     */
    @Test
    void createExport_catalogFails_storesNothing() {
        when(catalogClient.exportMyData(anyString())).thenThrow(ExportUnavailableException.class);

        assertThrows(ExportUnavailableException.class, () -> dataExportService.createExport(USER_ID, ACCESS_TOKEN));

        verify(dataExportRepository, never()).save(any(DataExport.class));
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /**
     * Rule AC-2 (idea.md "Behavior", failure cases): Subscription cannot answer → nothing is
     * stored.
     * Sends: createExport with the Subscription client throwing ExportUnavailableException.
     * Expects: ExportUnavailableException; no save; no audit row.
     */
    @Test
    void createExport_subscriptionFails_storesNothing() {
        when(subscriptionClient.exportMyData(anyString())).thenThrow(ExportUnavailableException.class);

        assertThrows(ExportUnavailableException.class, () -> dataExportService.createExport(USER_ID, ACCESS_TOKEN));

        verify(dataExportRepository, never()).save(any(DataExport.class));
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------ createExport: the token

    /**
     * Rule AC-3 (idea.md "Behavior" 1: only the token's SHA-256 hash is stored): the answer holds
     * a 43-character Base64URL token; the row holds its SHA-256 hex (64 lower-case characters),
     * never the token; the row belongs to user 12.
     * Sends: createExport(12, "user-access-token").
     * Expects: downloadToken matches [A-Za-z0-9_-]{43}; tokenHash = sha256Hex(downloadToken),
     * 64 characters, different from the token; exportId 7; userId 12; usedAt null.
     */
    @Test
    void createExport_storesOnlyTheTokensHash() {
        ExportCreatedResponse created = dataExportService.createExport(USER_ID, ACCESS_TOKEN);

        String token = created.downloadToken();
        assertEquals(43, token.length());
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"), "Base64URL without padding");

        DataExport stored = savedExport();
        assertEquals(sha256Hex(token), stored.getTokenHash());
        assertEquals(64, stored.getTokenHash().length());
        assertNotEquals(token, stored.getTokenHash());
        assertFalse(stored.getPayload().contains(token), "the export must not contain its own token");
        assertEquals(EXPORT_ID, created.exportId());
        assertEquals(USER_ID, stored.getUserId());
        assertNull(stored.getUsedAt());
    }

    /**
     * Rule AC-3: two exports get two different tokens (32 fresh random bytes each).
     * Sends: createExport twice.
     * Expects: the two download tokens differ.
     */
    @Test
    void createExport_twice_givesDifferentTokens() {
        String first = dataExportService.createExport(USER_ID, ACCESS_TOKEN).downloadToken();
        String second = dataExportService.createExport(USER_ID, ACCESS_TOKEN).downloadToken();

        assertNotEquals(first, second);
    }

    /**
     * Rule AC-3 (idea.md "Behavior" 1: expiry 7 days ahead): the link expires 7 days after now.
     * Sends: createExport(12, "user-access-token") at NOW.
     * Expects: expiresAt = NOW + 7 days in the answer and in the stored row; createdAt = NOW.
     */
    @Test
    void createExport_expiresInSevenDays() {
        ExportCreatedResponse created = dataExportService.createExport(USER_ID, ACCESS_TOKEN);

        Instant sevenDaysAhead = NOW.plus(Duration.ofDays(7));
        assertEquals(sevenDaysAhead, created.expiresAt());
        assertEquals(sevenDaysAhead, savedExport().getExpiresAt());
        assertEquals(NOW, savedExport().getCreatedAt());
    }

    /**
     * Rule AC-3 (SPEC-R2 3.2): a stored export is audited as EXPORT_REQUESTED by the user, on
     * resource DATA_EXPORT with the export's id.
     * Sends: createExport(12, "user-access-token").
     * Expects: record(actor (12, USER), "EXPORT_REQUESTED", "DATA_EXPORT", "7", SUCCESS, ...).
     */
    @Test
    void createExport_auditsExportRequested() {
        dataExportService.createExport(USER_ID, ACCESS_TOKEN);

        verify(auditService).record(eq(USER_ACTOR), eq("EXPORT_REQUESTED"), eq("DATA_EXPORT"), eq("7"),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    // ------------------------------------------------------------------ download

    /**
     * Rule AC-4 (idea.md "Behavior" 2): a valid link returns the payload once, marks it used at
     * now, and is audited as EXPORT_DOWNLOADED by the export's user.
     * Sends: download(token) for an export created an hour ago, not used.
     * Expects: the payload text; usedAt = NOW; record(actor (12, USER), "EXPORT_DOWNLOADED",
     * "DATA_EXPORT", "7", SUCCESS, ...).
     */
    @Test
    void download_validLink_returnsPayloadAndMarksUsed() {
        String token = "a".repeat(43);
        DataExport export = storedExport(token, NOW.minus(Duration.ofHours(1)));

        String payload = dataExportService.download(token);

        assertEquals("{\"account\":{}}", payload);
        assertEquals(NOW, export.getUsedAt());
        verify(auditService).record(eq(USER_ACTOR), eq("EXPORT_DOWNLOADED"), eq("DATA_EXPORT"), eq("7"),
                eq(AuditOutcome.SUCCESS), any(), any());
    }

    /**
     * Rule AC-4 (idea.md failure cases: the same link a second time → 410): a used link is gone.
     * Sends: download(token) for an export whose usedAt is already set.
     * Expects: RequestRefusedException 410 "This download link has expired or was already used";
     * no audit row.
     */
    @Test
    void download_usedLink_is410() {
        String token = "b".repeat(43);
        DataExport export = storedExport(token, NOW.minus(Duration.ofHours(1)));
        export.markUsed(NOW.minus(Duration.ofMinutes(5)));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> dataExportService.download(token));

        assertEquals(HttpStatus.GONE, refused.getStatus());
        assertEquals(GONE_MESSAGE, refused.getMessage());
        verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    /**
     * Rule AC-4 (idea.md failure cases: a link 8 days old → 410).
     * Sends: download(token) for an export created 8 days ago (expired 1 day ago), never used.
     * Expects: RequestRefusedException 410 with the message; usedAt stays null.
     */
    @Test
    void download_expiredLink_is410() {
        String token = "c".repeat(43);
        DataExport export = storedExport(token, NOW.minus(Duration.ofDays(8)));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> dataExportService.download(token));

        assertEquals(HttpStatus.GONE, refused.getStatus());
        assertEquals(GONE_MESSAGE, refused.getMessage());
        assertNull(export.getUsedAt());
    }

    /**
     * Rule AC-4 (spec.md contract: "expiresAt not after now" is refused): a link that expires at
     * exactly this moment is already gone.
     * Sends: download(token) for an export created exactly 7 days ago.
     * Expects: RequestRefusedException 410.
     */
    @Test
    void download_expiringExactlyNow_is410() {
        String token = "d".repeat(43);
        storedExport(token, NOW.minus(Duration.ofDays(7)));

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> dataExportService.download(token));

        assertEquals(HttpStatus.GONE, refused.getStatus());
    }

    /**
     * Rule AC-4 (idea.md failure cases: an unknown token → 410).
     * Sends: download("not-a-real-token"); no row has its hash.
     * Expects: RequestRefusedException 410 with the message; the lookup used the token's hash.
     */
    @Test
    void download_unknownToken_is410() {
        when(dataExportRepository.findWithLockByTokenHash(anyString())).thenReturn(Optional.empty());

        RequestRefusedException refused = assertThrows(RequestRefusedException.class,
                () -> dataExportService.download("not-a-real-token"));

        assertEquals(HttpStatus.GONE, refused.getStatus());
        assertEquals(GONE_MESSAGE, refused.getMessage());
        verify(dataExportRepository).findWithLockByTokenHash(sha256Hex("not-a-real-token"));
    }

    // ------------------------------------------------------------------ helpers

    /** @return the one DataExport passed to save */
    private DataExport savedExport() {
        ArgumentCaptor<DataExport> captor = ArgumentCaptor.forClass(DataExport.class);
        verify(dataExportRepository).save(captor.capture());
        return captor.getValue();
    }

    /**
     * Puts an export of user 12 with id 7 behind the hash of {@code token}; it expires 7 days
     * after {@code createdAt}.
     *
     * @param token     the raw download token
     * @param createdAt when the export was made
     * @return the stored export
     */
    private DataExport storedExport(String token, Instant createdAt) {
        DataExport export = new DataExport(USER_ID, sha256Hex(token), "{\"account\":{}}", createdAt,
                createdAt.plus(Duration.ofDays(7)));
        ReflectionTestUtils.setField(export, "id", EXPORT_ID);
        when(dataExportRepository.findWithLockByTokenHash(sha256Hex(token))).thenReturn(Optional.of(export));
        return export;
    }

    /**
     * SHA-256 of a text, as 64 lower-case hex characters (as RefreshTokenService hashes tokens).
     *
     * @param text the text
     * @return the hex digest
     */
    private static String sha256Hex(String text) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
