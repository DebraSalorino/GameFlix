package com.gameflix.catalog;

import com.gameflix.catalog.dto.GamePlayCount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Reads and writes {@link PlayHistory} rows.
 *
 * <p>Where it sits: {@link PlayHistoryService} → <b>PlayHistoryRepository</b> → table
 * {@code play_history}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 6.3 and 6.5.
 */
public interface PlayHistoryRepository extends JpaRepository<PlayHistory, PlayHistory.Key> {

    /**
     * One profile's history. "IdProfileId" reaches into the embedded key ({@code id.profileId}).
     *
     * @param userId    the account (the token's {@code sub})
     * @param profileId the profile (the token's {@code profileId})
     * @return the rows, most recently played first
     */
    List<PlayHistory> findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(Long userId, Long profileId);

    /**
     * Every game's total plays over all profiles, for "Popular on GameFlix" (REQ-CAT-019).
     *
     * @return one entry per game that has been played
     */
    // @Query: the JPQL written out; "new ...GamePlayCount(...)" builds one record per result row.
    @Query("SELECT new com.gameflix.catalog.dto.GamePlayCount(h.id.gameId, SUM(h.playCount)) "
            + "FROM PlayHistory h GROUP BY h.id.gameId")
    List<GamePlayCount> totalPlaysPerGame();

    /**
     * Deletes one profile's history, only within one account (docs/SPEC-R2.md section 6.5).
     *
     * @param userId    the account
     * @param profileId the profile
     * @return how many rows were deleted
     */
    // @Modifying: this query changes rows (it must run inside a transaction).
    @Modifying
    @Query("DELETE FROM PlayHistory h WHERE h.userId = :userId AND h.id.profileId = :profileId")
    int deleteByUserAndProfile(@Param("userId") Long userId, @Param("profileId") Long profileId);

    /**
     * Every play-history row of one account, all profiles, most recent first: the data export.
     *
     * @param userId the account
     * @return its play history
     */
    List<PlayHistory> findByUserIdOrderByLastPlayedAtDesc(Long userId);

    /**
     * Deletes every play-history row of one user, all profiles: the anonymization of a deleted account
     * (docs/SPEC-R2.md section 4.6).
     *
     * @param userId the user
     * @return how many rows were deleted
     */
    // @Modifying: this query changes rows. @Query: the JPQL written out.
    @Modifying
    @Query("DELETE FROM PlayHistory e WHERE e.userId = :userId")
    int deleteByUser(@Param("userId") Long userId);
}
