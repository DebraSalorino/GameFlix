package com.gameflix.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Reads and writes {@link Invoice} rows. Spring Data writes the SQL from the method names.
 *
 * <p>Where it sits: {@link SubscriptionService} → <b>InvoiceRepository</b> → table {@code invoice}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 7.1 and 7.2 (billing history).
 */
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    /**
     * @param userId the owner
     * @return the user's invoices, newest first (ties: the higher id first)
     */
    List<Invoice> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);
}
