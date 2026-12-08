package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

/**
 * Reads and writes {@link PlaySession} rows.
 *
 * <p>Where it sits: {@link EntitlementService} → <b>repository</b> → database. Inherited methods
 * used: {@code save}, {@code findById}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (sessions; M-05, M-06). Whether an open session is still
 * active (seen within the stale window) is decided in Java, so it can be unit-tested.
 */
public interface PlaySessionRepository extends JpaRepository<PlaySession, Long> {

    /**
     * The user's sessions that have not been ended, newest first.
     *
     * @param userId the user's id
     * @return open sessions, possibly stale
     */
    List<PlaySession> findByUserIdAndEndedAtIsNullOrderByStartedAtDesc(Long userId);

    /**
     * Open sessions last seen before a moment; the lifecycle job closes them as STALE
     * (docs/SPEC-R2.md section 7.6; REQ-ENT-018).
     *
     * @param moment now minus the stale time
     * @return the stale open sessions
     */
    List<PlaySession> findByEndedAtIsNullAndLastSeenAtBefore(Instant moment);

    /**
     * Every play session of one user, ended ones included, newest first: the data export.
     *
     * @param userId the user
     * @return the sessions
     */
    List<PlaySession> findByUserIdOrderByStartedAtDesc(Long userId);
}
