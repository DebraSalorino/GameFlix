package com.gameflix.subscription;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Writes and reads {@link AuditLogEntry} rows, and nothing else.
 *
 * <p>Where it sits: {@link AuditService} → <b>repository</b> → {@code audit_log}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2. SECURITY: this extends Spring Data's bare
 * {@code Repository}, not {@code JpaRepository}, so it has no inherited delete or update
 * methods: only the two declared below exist. That is how the log stays append-only in code
 * (D-73; the database itself does not forbid UPDATE or DELETE, see docs/TECH_DEBT.md).
 */
// Repository<AuditLogEntry, Long>: a marker telling Spring Data to implement the methods declared
// here, for AuditLogEntry objects with Long ids.
public interface AuditLogRepository extends Repository<AuditLogEntry, Long> {

    /**
     * Inserts a new entry.
     *
     * @param entry the entry to store
     * @return the stored entry, with its id
     */
    AuditLogEntry save(AuditLogEntry entry);

    /**
     * One page of entries, newest first (ties broken by id, newest first).
     *
     * @param pageable which page and how many per page
     * @return the page
     */
    Page<AuditLogEntry> findAllByOrderByOccurredAtDescIdDesc(Pageable pageable);
}
