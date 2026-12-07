package com.gameflix.web.dto;

import java.time.Instant;

/**
 * One account as Auth shows it to an administrator ({@code GET /api/v1/admin/accounts}).
 *
 * @param userId       the account's id
 * @param username     the username
 * @param email        the email
 * @param region       US, EU or UK
 * @param role         USER or ADMIN
 * @param status       LOCKED or ACTIVE
 * @param profileCount how many profiles it has
 * @param lockedUntil  when the lock ends, or null
 * @param createdAt    when it was created
 */
public record AdminAccount(Long userId, String username, String email, String region, String role, String status,
                           long profileCount, Instant lockedUntil, Instant createdAt) {
}
