package com.gameflix.subscription;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link EntitlementOverride} rows. Spring Data writes the SQL from the method name.
 *
 * <p>Where it sits: {@link EntitlementService} → <b>EntitlementOverrideRepository</b> → table
 * {@code entitlement_override}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 7.8.
 */
public interface EntitlementOverrideRepository extends JpaRepository<EntitlementOverride, Long> {

    /**
     * @param userId the user
     * @param gameId the game
     * @param moment usually now
     * @return true when an override for this user and game expires after the moment
     */
    boolean existsByUserIdAndGameIdAndExpiresAtAfter(Long userId, Long gameId, Instant moment);

    /**
     * Every override of one user, newest first, for the administrator's account page (SPEC-R2 7.9).
     *
     * @param userId the user
     * @return the overrides, expired ones included
     */
    List<EntitlementOverride> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    /**
     * The unexpired override of this user for this game that lasts longest, for the date the
     * access explanation shows (run 34). Spring writes the query from the method's name.
     *
     * @param userId the user
     * @param gameId the game
     * @param moment now; an override ending at or before it no longer counts
     * @return the override, or empty
     */
    Optional<EntitlementOverride> findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(Long userId, Long gameId, Instant moment);

    /**
     * Deletes every entitlement override of one user, all profiles: the anonymization of a deleted account
     * (docs/SPEC-R2.md section 4.6).
     *
     * @param userId the user
     * @return how many rows were deleted
     */
    // @Modifying: this query changes rows. @Query: the JPQL written out.
    @Modifying
    @Query("DELETE FROM EntitlementOverride e WHERE e.userId = :userId")
    int deleteByUser(@Param("userId") Long userId);
}
