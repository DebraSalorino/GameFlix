package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * One entitlement override as an administrator sees it (docs/SPEC-R2.md section 7.9).
 *
 * @param overrideId the override's id
 * @param userId     the user who may play
 * @param gameId     the game
 * @param reason     why
 * @param expiresAt  the first moment it no longer counts
 * @param createdBy  the administrator who created it
 * @param createdAt  when
 */
public record OverrideResponse(Long overrideId, Long userId, Long gameId, String reason, Instant expiresAt,
                               Long createdBy, Instant createdAt) {
}
