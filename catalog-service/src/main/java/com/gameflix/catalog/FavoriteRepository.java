package com.gameflix.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Reads and writes {@link Favorite} rows. Spring Data writes the SQL from the method names.
 *
 * <p>Where it sits: {@link FavoriteService} → <b>FavoriteRepository</b> → table {@code favorite}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.2.
 */
public interface FavoriteRepository extends JpaRepository<Favorite, Favorite.Key> {

    /**
     * One profile's favorites. "IdProfileId" reaches into the embedded key ({@code id.profileId}).
     *
     * @param userId    the account (from the token's {@code sub})
     * @param profileId the profile (from the token's {@code profileId})
     * @return the favorites, newest first
     */
    List<Favorite> findByUserIdAndIdProfileIdOrderByCreatedAtDesc(Long userId, Long profileId);

    /**
     * Deletes one profile's favorites, only within one account (docs/SPEC-R2.md section 6.5).
     *
     * @param userId    the account
     * @param profileId the profile
     * @return how many rows were deleted
     */
    // @Modifying: this query changes rows. @Query: the JPQL written out.
    @Modifying
    @Query("DELETE FROM Favorite f WHERE f.userId = :userId AND f.id.profileId = :profileId")
    int deleteByUserAndProfile(@Param("userId") Long userId, @Param("profileId") Long profileId);

    /**
     * Every favorite of one account, all profiles, newest first: the data export (SPEC-R2 4.6).
     *
     * @param userId the account
     * @return its favorites
     */
    List<Favorite> findByUserIdOrderByCreatedAtDesc(Long userId);

    /**
     * Deletes every favorite of one user, all profiles: the anonymization of a deleted account
     * (docs/SPEC-R2.md section 4.6).
     *
     * @param userId the user
     * @return how many rows were deleted
     */
    // @Modifying: this query changes rows. @Query: the JPQL written out.
    @Modifying
    @Query("DELETE FROM Favorite e WHERE e.userId = :userId")
    int deleteByUser(@Param("userId") Long userId);
}
