package com.gameflix.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

/**
 * Unit tests for {@link RefreshTokenService} (run 06-refresh-tokens, spec.md AC-1 to AC-5;
 * docs/SPEC-R2.md section 4.3; REQ-SEC-003 to 005).
 *
 * <p>Where it sits: the service is called by {@link AuthService} on login, refresh and logout.
 * Here it is called directly. The repository is a Mockito stand-in backed by a plain
 * {@code Map} (the "database" of this test, keyed by token hash), so a token saved by one call is
 * found by the next, exactly as with MySQL. "Now" comes from a fixed {@link Clock}; to move time
 * forward a test builds a second service with a later clock over the same map.
 */
// @ExtendWith(MockitoExtension.class): lets Mockito create the @Mock objects before each test.
@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    /** The moment every test starts at. */
    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    /** The refresh token lifetime from SPEC-R2 section 4.3. */
    private static final Duration SEVEN_DAYS = Duration.ofDays(7);

    /** Base64URL without padding of 32 bytes is exactly 43 characters from this alphabet. */
    private static final String TOKEN_PATTERN = "^[A-Za-z0-9_-]{43}$";

    // @Mock: a stand-in for the repository; setUp teaches it to read and write the map below.
    @Mock
    private RefreshTokenRepository repository;

    /** The in-test database: token hash → stored row. */
    private final Map<String, RefreshToken> database = new HashMap<>();

    /** The service under test, with its clock stopped at T0. */
    private RefreshTokenService service;

    /**
     * Connects the mock repository to the in-test map and builds the service at T0. The stubs are
     * lenient because not every test calls every repository method.
     */
    @BeforeEach
    void setUp() {
        // save stores the row under its hash and hands it back, as JPA's save does.
        lenient().when(repository.save(any(RefreshToken.class))).thenAnswer(invocation -> {
            RefreshToken row = invocation.getArgument(0);
            database.put(row.getTokenHash(), row);
            return row;
        });

        // saveAll does the same for several rows (the service may revoke a family with it).
        lenient().when(repository.saveAll(anyIterable())).thenAnswer(invocation -> {
            Iterable<RefreshToken> rows = invocation.getArgument(0);
            List<RefreshToken> saved = new ArrayList<>();
            for (RefreshToken row : rows) {
                database.put(row.getTokenHash(), row);
                saved.add(row);
            }
            return saved;
        });

        // findByTokenHash looks the hash up in the map.
        lenient().when(repository.findByTokenHash(anyString())).thenAnswer(invocation -> {
            String hash = invocation.getArgument(0);
            return Optional.ofNullable(database.get(hash));
        });

        // findByFamilyId returns every row of that family.
        lenient().when(repository.findByFamilyId(anyString())).thenAnswer(invocation -> {
            String familyId = invocation.getArgument(0);
            List<RefreshToken> family = new ArrayList<>();
            for (RefreshToken row : database.values()) {
                if (familyId.equals(row.getFamilyId())) {
                    family.add(row);
                }
            }
            return family;
        });

        service = serviceAt(T0);
    }

    // ------------------------------------------------------------------ AC-1 issue

    /**
     * Rule AC-1: a refresh token is 32 random bytes in Base64URL (43 characters), and only its
     * SHA-256 hash is stored; it lives 7 days; a null family id starts a new UUID family.
     * Sends: issue(7, null, null) at T0.
     * Expects: a 43-character Base64URL token; expiresAt = T0 + 7 days; one stored row whose
     * tokenHash is hash(token), 64 lower-case hex characters equal to an independent SHA-256, and
     * not the raw token; userId 7; a familyId that parses as a UUID; createdAt T0; not used or revoked.
     */
    @Test
    void issue_returnsBase64UrlToken_andStoresOnlyItsHash() throws Exception {
        RefreshTokenService.IssuedRefreshToken issued = service.issue(7L, null, null);

        String token = issued.token();
        assertTrue(token.matches(TOKEN_PATTERN), "token must be 43 Base64URL characters");
        assertEquals(T0.plus(SEVEN_DAYS), issued.expiresAt());

        // hash() must be plain SHA-256 written as lower-case hex.
        String expectedHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expectedHash, RefreshTokenService.hash(token));
        assertTrue(RefreshTokenService.hash(token).matches("^[0-9a-f]{64}$"));

        // SECURITY: exactly one row was stored, under the hash; the raw token is stored nowhere.
        assertEquals(1, database.size());
        RefreshToken row = database.get(expectedHash);
        assertNotNull(row);
        assertEquals(expectedHash, row.getTokenHash());
        assertNotEquals(token, row.getTokenHash());
        assertNull(database.get(token));

        assertEquals(7L, row.getUserId());
        assertEquals(T0, row.getCreatedAt());
        assertEquals(T0.plus(SEVEN_DAYS), row.getExpiresAt());
        assertNull(row.getUsedAt());
        assertNull(row.getRevokedAt());
        assertNull(row.getSelectedProfileId());

        // A new family: the id is a UUID (UUID.fromString throws if it is not).
        assertNotNull(row.getFamilyId());
        assertDoesNotThrow(() -> UUID.fromString(row.getFamilyId()));
    }

    /**
     * Rule AC-1: two logins get different tokens in different families.
     * Sends: issue(7, null, null) twice.
     * Expects: different tokens and different family ids.
     */
    @Test
    void issue_twiceWithoutFamily_givesDifferentTokensAndFamilies() {
        String first = service.issue(7L, null, null).token();
        String second = service.issue(7L, null, null).token();

        assertNotEquals(first, second);
        assertNotEquals(stored(first).getFamilyId(), stored(second).getFamilyId());
    }

    /**
     * Rule AC-2 (rotation keeps the family): a token issued with a family id joins that family and
     * keeps the selected profile.
     * Sends: issue(7, null, null), then issue(7, <that family>, 3).
     * Expects: the second row has the first row's familyId and selectedProfileId 3.
     */
    @Test
    void issue_withFamily_joinsThatFamily() {
        String first = service.issue(7L, null, null).token();
        String familyId = stored(first).getFamilyId();

        String second = service.issue(7L, familyId, 3L).token();

        assertEquals(familyId, stored(second).getFamilyId());
        assertEquals(3L, stored(second).getSelectedProfileId());
    }

    // ------------------------------------------------------------------ AC-2 consume

    /**
     * Rule AC-2: a valid, unused token is accepted once and marked used.
     * Sends: consume(A) at T0 for a token A just issued.
     * Expects: the stored row for A is returned, with usedAt = T0 and revokedAt still null.
     */
    @Test
    void consume_validToken_returnsRowAndMarksItUsed() {
        String tokenA = service.issue(7L, null, null).token();
        RefreshToken rowA = stored(tokenA);

        RefreshToken consumed = service.consume(tokenA);

        assertSame(rowA, consumed);
        assertEquals(7L, consumed.getUserId());
        assertEquals(T0, consumed.getUsedAt());
        assertNull(consumed.getRevokedAt());
        assertEquals(T0, stored(tokenA).getUsedAt());
    }

    // ------------------------------------------------------------------ AC-3 reuse

    /**
     * Rule AC-3 (REQ-SEC-005): a token used a second time is theft; the whole family is revoked.
     * Sends: issue A; issue B in A's family (as a refresh would); consume(A); consume(A) again.
     * Expects: the second consume throws RefreshRejectedException; A and B both have
     * revokedAt = T0; consume(B) then throws too.
     */
    @Test
    void consume_reusedToken_revokesWholeFamily() {
        String tokenA = service.issue(7L, null, null).token();
        String familyId = stored(tokenA).getFamilyId();
        String tokenB = service.issue(7L, familyId, null).token();

        service.consume(tokenA);

        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenA));

        // SECURITY: every token of the family is now revoked, including B, which was never used.
        assertEquals(T0, stored(tokenA).getRevokedAt());
        assertEquals(T0, stored(tokenB).getRevokedAt());

        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenB));
    }

    /**
     * Rule AC-3: revoking a family does not touch another family.
     * Sends: tokens A (family 1) and C (family 2); consume(A) twice.
     * Expects: C is not revoked and can still be consumed.
     */
    @Test
    void consume_reusedToken_leavesOtherFamiliesAlone() {
        String tokenA = service.issue(7L, null, null).token();
        String tokenC = service.issue(7L, null, null).token();

        service.consume(tokenA);
        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenA));

        assertNull(stored(tokenC).getRevokedAt());
        assertNotNull(service.consume(tokenC));
    }

    // ------------------------------------------------------------------ AC-4 refusals

    /**
     * Rule AC-4: an unknown token is refused.
     * Sends: consume of a well-formed token that was never issued.
     * Expects: RefreshRejectedException.
     */
    @Test
    void consume_unknownToken_isRejected() {
        assertThrows(RefreshRejectedException.class,
                () -> service.consume("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"));
    }

    /**
     * EDGE CASE. Rule AC-4: a missing token is refused, not a crash.
     * Sends: consume(null), consume(""), consume("   ").
     * Expects: RefreshRejectedException each time.
     */
    @Test
    void consume_nullOrBlank_isRejected() {
        assertThrows(RefreshRejectedException.class, () -> service.consume(null));
        assertThrows(RefreshRejectedException.class, () -> service.consume(""));
        assertThrows(RefreshRejectedException.class, () -> service.consume("   "));
    }

    /**
     * Rule AC-4: a revoked token is refused.
     * Sends: issue A, revokeFamily(A), consume(A).
     * Expects: RefreshRejectedException.
     */
    @Test
    void consume_revokedToken_isRejected() {
        String tokenA = service.issue(7L, null, null).token();
        service.revokeFamily(tokenA);

        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenA));
    }

    /**
     * Rule AC-4: an expired token is refused.
     * Sends: issue A at T0; consume(A) with a clock at T0 + 7 days + 1 second.
     * Expects: RefreshRejectedException, and A is not marked used.
     */
    @Test
    void consume_expiredToken_isRejected() {
        String tokenA = service.issue(7L, null, null).token();
        RefreshTokenService later = serviceAt(T0.plus(SEVEN_DAYS).plusSeconds(1));

        assertThrows(RefreshRejectedException.class, () -> later.consume(tokenA));
        assertNull(stored(tokenA).getUsedAt());
    }

    /**
     * EDGE CASE. Rule AC-4 (contract: "expiresAt not after now" is expired): at the exact expiry
     * moment the token is already refused; one second before, it is accepted.
     * Sends: tokens A and B issued at T0; consume(A) at exactly T0 + 7 days; consume(B) at
     * T0 + 7 days - 1 second.
     * Expects: A throws RefreshRejectedException; B is accepted.
     */
    @Test
    void consume_atExactExpiry_isRejected_justBeforeIsAccepted() {
        String tokenA = service.issue(7L, null, null).token();
        String tokenB = service.issue(7L, null, null).token();

        RefreshTokenService atExpiry = serviceAt(T0.plus(SEVEN_DAYS));
        assertThrows(RefreshRejectedException.class, () -> atExpiry.consume(tokenA));

        RefreshTokenService justBefore = serviceAt(T0.plus(SEVEN_DAYS).minusSeconds(1));
        assertNotNull(justBefore.consume(tokenB));
    }

    // ------------------------------------------------------------------ AC-5 logout

    /**
     * Rule AC-5: logout revokes the token's whole family.
     * Sends: A issued, B issued in A's family; revokeFamily(B).
     * Expects: A and B both have revokedAt = T0; consume(B) and consume(A) then throw.
     */
    @Test
    void revokeFamily_revokesEveryTokenOfTheFamily() {
        String tokenA = service.issue(7L, null, null).token();
        String familyId = stored(tokenA).getFamilyId();
        String tokenB = service.issue(7L, familyId, null).token();

        service.revokeFamily(tokenB);

        assertEquals(T0, stored(tokenA).getRevokedAt());
        assertEquals(T0, stored(tokenB).getRevokedAt());
        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenB));
        assertThrows(RefreshRejectedException.class, () -> service.consume(tokenA));
    }

    /**
     * EDGE CASE. Rule AC-5: logout with an unknown or missing token does nothing and does not fail
     * (the endpoint answers 204 always).
     * Sends: revokeFamily("unknown") and revokeFamily(null), with one real token C in the database.
     * Expects: no exception; C is still not revoked.
     */
    @Test
    void revokeFamily_unknownOrNull_doesNothing() {
        String tokenC = service.issue(7L, null, null).token();

        assertDoesNotThrow(() -> service.revokeFamily("unknown"));
        assertDoesNotThrow(() -> service.revokeFamily(null));

        assertNull(stored(tokenC).getRevokedAt());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Builds a service over the same mock repository with its clock stopped at the given moment.
     *
     * @param now the instant the service reads as "now"
     * @return a new service
     */
    private RefreshTokenService serviceAt(Instant now) {
        return new RefreshTokenService(repository, Clock.fixed(now, ZoneOffset.UTC));
    }

    /**
     * Finds the stored row of a raw token by its hash, failing the test if there is none.
     *
     * @param rawToken the token as the client holds it
     * @return the stored row
     */
    private RefreshToken stored(String rawToken) {
        RefreshToken row = database.get(RefreshTokenService.hash(rawToken));
        assertNotNull(row, "no stored row for this token");
        return row;
    }
}
