package com.gameflix.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads, saves and deletes single {@link TierScheduleEntry} rows (inherited methods), for the
 * administrator's tier-schedule endpoints.
 *
 * <p>Where it sits: {@link AdminGameService} → <b>TierScheduleEntryRepository</b> → table
 * {@code tier_schedule}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.6.
 */
public interface TierScheduleEntryRepository extends JpaRepository<TierScheduleEntry, Long> {
}
