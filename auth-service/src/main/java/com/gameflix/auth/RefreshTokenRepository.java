package com.gameflix.auth;

import org.springframework.data.jpa.repository.JpaRepository;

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
     * @return every refresh token of that account (used to sign it out everywhere)
     */
    List<RefreshToken> findByUserId(Long userId);
}
