package com.gameflix.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link RefreshToken} rows.
 *
 * <p>Where it sits: {@link RefreshTokenService} → <b>repository</b> → {@code refresh_token}.
 * Spring Data builds each query from the method name.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 (look a token up by its hash; revoke a family).
 */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /**
     * @param tokenHash SHA-256 hex of a token
     * @return the row with that hash, if any
     */
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * @param familyId a sign-in family
     * @return every token of that family
     */
    List<RefreshToken> findByFamilyId(String familyId);

    /**
     * @param userId an account
     * @return every refresh token of that account
     */
    List<RefreshToken> findByUserId(Long userId);

    /**
     * Revokes every not-yet-revoked token of an account in one SQL statement, so it either
     * happens completely or not at all (run 07 review). "VERSIONED" also raises each row's
     * version, so a refresh that read one of these tokens just before cannot save it afterwards
     * (its save fails and is treated as reuse).
     *
     * @param userId the account
     * @param now    the moment of revocation
     * @return how many tokens were revoked
     */
    // @Modifying: this query changes rows. @Transactional: run it in its own transaction.
    // @Query: the JPQL written out (an UPDATE cannot be derived from a method name).
    @Modifying
    @Transactional
    @Query("UPDATE VERSIONED RefreshToken t SET t.revokedAt = :now WHERE t.userId = :userId AND t.revokedAt IS NULL")
    int revokeAllOfUser(@Param("userId") Long userId, @Param("now") Instant now);

    /**
     * Forgets a deleted profile on every refresh token that had selected it, so the next refresh
     * gives a token without {@code profileId} (run 09).
     *
     * @param userId    the profile's account; its index keeps the update (and its locks) to that
     *                  account's rows only (run 09 review)
     * @param profileId the deleted profile
     * @return how many tokens changed
     */
    @Modifying
    @Transactional
    @Query("UPDATE VERSIONED RefreshToken t SET t.selectedProfileId = NULL WHERE t.userId = :userId AND t.selectedProfileId = :profileId")
    int clearSelectedProfile(@Param("userId") Long userId, @Param("profileId") Long profileId);

    /**
     * Deletes every refresh token of one account (the anonymization, docs/SPEC-R2.md section 4.6).
     *
     * @param userId the account
     */
    // @Transactional: a derived delete must run inside a transaction.
    @Transactional
    void deleteByUserId(Long userId);
}
