package com.gameflix.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reads and writes {@link User} rows in the {@code users} table.
 *
 * <p>Where it sits: controller → service → <b>repository</b> → database. Spring Data JPA writes
 * the implementation of this interface at startup, so there is no class to write by hand.
 * Inherited methods used by this project: {@code saveAndFlush} (register) and {@code findById}
 * ({@code /api/users/me}).
 *
 * <p>Satisfies SPEC.md section 3 ("UserRepository extends JpaRepository&lt;User, Long&gt; with
 * findByEmail"), plus {@code findByUsername} for the legacy login (docs/SPEC.md section 5).
 */
// JpaRepository<User, Long>: "a repository of User objects whose id (primary key) is a Long".
// Extending it gives us save, find, delete and count methods without writing any SQL.
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Finds the account with this email. Spring builds the query from the method name
     * ({@code SELECT ... FROM users WHERE email = ?}).
     *
     * @param email the email, already trimmed and lower-cased
     * @return the matching user, or an empty Optional if no account uses this email
     */
    Optional<User> findByEmail(String email);

    /**
     * Finds the account with this username, for the legacy {@code POST /login} (SPEC section 5, M-02).
     * The column's collation (utf8mb4_0900_ai_ci, MySQL's default) ignores letter case, so
     * "Debra_S" finds "debra_s".
     *
     * @param username the username as the client sent it
     * @return the matching user, or an empty Optional if no account has this username
     */
    Optional<User> findByUsername(String username);

    /**
     * Loads an account and locks its row until the transaction ends ("SELECT ... FOR UPDATE"), so
     * profile changes for one account happen one after another (run 09: at most five, never the
     * last one).
     *
     * @param id the account
     * @return the account, or empty
     */
    // @Lock(PESSIMISTIC_WRITE): other transactions wait for this row. @Query: the JPQL written out.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    /**
     * Up to 20 accounts whose username or email contains the text, oldest first, for the
     * administrator's search (docs/SPEC-R2.md section 4.7). Spring builds the query from the name
     * ({@code WHERE username LIKE %?% OR email LIKE %?% ORDER BY id LIMIT 20}).
     *
     * @param username the text to find in usernames
     * @param email    the same text, to find in emails
     * @return the matching accounts
     */
    List<User> findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc(String username, String email);

    /**
     * Accounts in one status whose deletion was requested at or before a moment: the accounts
     * due for anonymization (docs/SPEC-R2.md section 4.6).
     *
     * @param status PENDING_DELETION
     * @param moment now minus the recovery period
     * @return those accounts
     */
    List<User> findByStatusAndDeletionRequestedAtLessThanEqual(AccountStatus status, Instant moment);
}
