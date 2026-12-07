package com.gameflix.auth;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues, rotates and revokes refresh tokens.
 *
 * <p>Where it sits: {@link TokenService} calls {@link #issue} at sign-in and on every refresh;
 * {@link AuthService} calls {@link #consume} for {@code POST /api/v1/auth/refresh} and
 * {@link #revokeFamily} for {@code POST /api/v1/auth/logout}. Rows live in {@code refresh_token}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 (opaque token of 32 random bytes, Base64URL, 7 days,
 * only its SHA-256 stored; rotation in a family; reuse revokes the family — REQ-SEC-003 to 005;
 * ADR-006).
 */
// @Service: Spring creates one shared instance of this class and injects it where needed.
@Service
public class RefreshTokenService {

    // A refresh token works for 7 days (docs/SPEC-R2.md section 4.3).
    private static final Duration LIFETIME = Duration.ofDays(7);

    // SECURITY: a cryptographically strong random source for the token bytes.
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository repository;
    private final Clock clock;

    /**
     * A token just issued: the raw value goes to the client once; only its hash is kept.
     *
     * @param token     the raw token (43 Base64URL characters)
     * @param expiresAt when it stops working
     */
    public record IssuedRefreshToken(String token, Instant expiresAt) {
    }

    /**
     * @param repository reads and writes refresh tokens
     * @param clock      the time source (fixed in tests)
     */
    public RefreshTokenService(RefreshTokenRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * SHA-256 of a token, as 64 lower-case hex characters. Used to store and to look tokens up.
     *
     * @param rawToken the raw token
     * @return its hash
     */
    public static String hash(String rawToken) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            // Every Java runtime must provide SHA-256, so this cannot happen.
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    /**
     * Creates a new refresh token and stores its hash.
     *
     * @param userId            the account
     * @param familyId          the sign-in family to join, or null to start a new family (a new sign-in)
     * @param selectedProfileId the selected profile to carry along, or null
     * @return the raw token (shown to the client once) and its expiry
     */
    public IssuedRefreshToken issue(Long userId, String familyId, Long selectedProfileId) {
        Instant now = clock.instant();

        // A new sign-in starts a new family.
        String family = familyId;
        if (family == null) {
            family = UUID.randomUUID().toString();
        }

        // SECURITY: 32 random bytes (256 bits), written as Base64URL without padding: 43 characters
        // that are safe in a cookie or JSON. Only the hash is stored.
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        Instant expiresAt = now.plus(LIFETIME);
        repository.save(new RefreshToken(userId, family, hash(rawToken), selectedProfileId, now, expiresAt));
        return new IssuedRefreshToken(rawToken, expiresAt);
    }

    /**
     * Uses a refresh token once. A token that was already used is the sign of a stolen copy, so
     * its whole family is revoked (REQ-SEC-005).
     *
     * @param rawToken the token the client sent
     * @return the token row, now marked used (its family and profile carry over to the new token)
     * @throws RefreshRejectedException if the token is missing, unknown, revoked, expired or reused
     */
    public RefreshToken consume(String rawToken) {
        Instant now = clock.instant();

        // A missing token can never match.
        if (rawToken == null || rawToken.isBlank()) {
            throw new RefreshRejectedException();
        }

        // Look it up by its hash.
        Optional<RefreshToken> found = repository.findByTokenHash(hash(rawToken));
        if (found.isEmpty()) {
            throw new RefreshRejectedException();
        }
        RefreshToken token = found.get();

        // Revoked or expired: refuse.
        if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw new RefreshRejectedException();
        }

        // SECURITY: already used means someone else has a copy; end the whole sign-in family.
        if (token.getUsedAt() != null) {
            revokeAll(token.getFamilyId(), now);
            throw new RefreshRejectedException();
        }

        // Good: mark it used so it can never be exchanged again.
        token.markUsed(now);
        try {
            repository.save(token);
        } catch (OptimisticLockingFailureException usedAtTheSameMoment) {
            // SECURITY: another request used this very token in the same instant (its save won).
            // Two holders of one token is exactly what reuse detection is for: end the family.
            revokeAll(token.getFamilyId(), now);
            throw new RefreshRejectedException();
        }
        return token;
    }

    /**
     * Ends the sign-in family of a token (logout). An unknown or missing token changes nothing.
     *
     * @param rawToken the token the client sent, or null
     */
    public void revokeFamily(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        Optional<RefreshToken> found = repository.findByTokenHash(hash(rawToken));
        if (found.isEmpty()) {
            return;
        }
        revokeAll(found.get().getFamilyId(), clock.instant());
    }

    /**
     * Stores the selected profile on a sign-in's current refresh token, so the next refresh keeps
     * it (docs/SPEC-R2.md section 4.4).
     *
     * @param rawToken  the refresh token the client sent
     * @param userId    the account that must own it
     * @param profileId the selected profile
     * @throws RefreshRejectedException if the token is unknown, another account's, used, revoked
     *         or expired (→ 401 "Please sign in again")
     */
    public void selectProfile(String rawToken, Long userId, Long profileId) {
        Instant now = clock.instant();
        if (rawToken == null || rawToken.isBlank()) {
            throw new RefreshRejectedException();
        }
        Optional<RefreshToken> found = repository.findByTokenHash(hash(rawToken));
        if (found.isEmpty()) {
            throw new RefreshRejectedException();
        }
        RefreshToken token = found.get();

        // SECURITY: only a live, unused token of this very account may carry the choice.
        boolean otherAccount = !token.getUserId().equals(userId);
        boolean notLive = token.getUsedAt() != null || token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now);
        if (otherAccount || notLive) {
            throw new RefreshRejectedException();
        }

        token.selectProfile(profileId);
        try {
            repository.save(token);
        } catch (OptimisticLockingFailureException usedMeanwhile) {
            // The token was used or revoked at the same moment: treat it as no longer valid.
            throw new RefreshRejectedException();
        }
    }

    /**
     * Forgets a deleted profile on every refresh token that selected it (run 09).
     *
     * @param userId    the profile's account
     * @param profileId the deleted profile
     */
    public void clearSelectedProfile(Long userId, Long profileId) {
        repository.clearSelectedProfile(userId, profileId);
    }

    /**
     * Signs an account out everywhere: revokes every refresh token of the user that is not revoked
     * yet (password change, docs/SPEC-R2.md section 4.3; later account deletion).
     *
     * @param userId the account
     */
    public void revokeAllForUser(Long userId) {
        // One UPDATE statement: all of the user's tokens or none (run 07 review).
        repository.revokeAllOfUser(userId, clock.instant());
    }

    /**
     * Revokes every token of a family that is not revoked yet.
     *
     * @param familyId the family
     * @param now      the moment of revocation
     */
    private void revokeAll(String familyId, Instant now) {
        List<RefreshToken> family = repository.findByFamilyId(familyId);
        for (RefreshToken member : family) {
            if (member.getRevokedAt() == null) {
                member.revoke(now);
            }
        }
        repository.saveAll(family);
    }
}
