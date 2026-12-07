package com.gameflix.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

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
}
