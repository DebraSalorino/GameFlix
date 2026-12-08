package com.gameflix.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Reads and writes {@link DataExport} rows. Spring Data writes the SQL from the method names.
 */
// JpaRepository<DataExport, Long>: save, find and count for DataExport rows with a Long id.
public interface DataExportRepository extends JpaRepository<DataExport, Long> {

    /**
     * Finds an export by its token's hash and locks the row until the transaction ends
     * ("SELECT ... FOR UPDATE"), so two downloads at the same moment cannot both succeed.
     *
     * @param tokenHash the SHA-256 hex of the download token
     * @return the export, if any
     */
    // @Lock(PESSIMISTIC_WRITE): the second download waits, then sees the row already used.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DataExport> findWithLockByTokenHash(String tokenHash);

    /**
     * Deletes every data export of one account (the anonymization, docs/SPEC-R2.md section 4.6).
     *
     * @param userId the account
     */
    // @Transactional: a derived delete must run inside a transaction.
    @Transactional
    void deleteByUserId(Long userId);
}
