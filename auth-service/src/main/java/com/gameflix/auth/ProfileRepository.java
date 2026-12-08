package com.gameflix.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link Profile} rows. Spring Data writes the SQL from the method names.
 *
 * <p>Where it sits: {@link ProfileService} → <b>ProfileRepository</b> → table {@code profile}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.4.
 */
public interface ProfileRepository extends JpaRepository<Profile, Long> {

    /**
     * @param userId an account
     * @return its profiles, oldest first
     */
    List<Profile> findByUserIdOrderByIdAsc(Long userId);

    /**
     * @param userId an account
     * @return how many profiles it has
     */
    long countByUserId(Long userId);

    /**
     * Finds a profile only if it belongs to the given account, so one account can never reach
     * another's profile by guessing its id.
     *
     * @param id     the profile
     * @param userId the account
     * @return the profile, or empty
     */
    Optional<Profile> findByIdAndUserId(Long id, Long userId);

    /**
     * Deletes every profile of one account (the anonymization, docs/SPEC-R2.md section 4.6).
     *
     * @param userId the account
     */
    // @Transactional: a derived delete must run inside a transaction.
    @Transactional
    void deleteByUserId(Long userId);
}
