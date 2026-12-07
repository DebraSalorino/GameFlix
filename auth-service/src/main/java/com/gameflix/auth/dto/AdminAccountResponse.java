package com.gameflix.auth.dto;

import java.time.Instant;

/**
 * One account as an administrator sees it (docs/SPEC-R2.md section 4.7). No password hash.
 *
 * @param userId       the account's id
 * @param username     the username
 * @param email        the email
 * @param region       US, EU or UK
 * @param role         USER or ADMIN
 * @param status       LOCKED while the lock lasts, else ACTIVE
 * @param profileCount how many profiles the account has
 * @param lockedUntil  when the lock ends, or null
 * @param createdAt    when the account was created
 */
public record AdminAccountResponse(Long userId, String username, String email, String region, String role,
                                   String status, long profileCount, Instant lockedUntil, Instant createdAt) {
}
