package com.gameflix.web.dto;

import java.time.Instant;

/**
 * One entitlement override, as Subscription shows it to an administrator.
 *
 * @param overrideId the override's id
 * @param userId     the user who may play
 * @param gameId     the game
 * @param reason     why
 * @param expiresAt  the first moment it no longer counts
 * @param createdBy  the administrator who created it
 * @param createdAt  when
 */
public record AccountOverride(Long overrideId, Long userId, Long gameId, String reason, Instant expiresAt,
                              Long createdBy, Instant createdAt) {
}
