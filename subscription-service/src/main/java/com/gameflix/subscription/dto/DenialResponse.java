package com.gameflix.subscription.dto;

/**
 * The 403 body of a refused play request, for example
 * {@code {"reasonCode":"TIER_TOO_LOW","message":"This game is included with Ultimate. Upgrade to play."}}.
 *
 * <p>Where it sits: built by {@code GlobalExceptionHandler} from a {@code PlayDeniedException}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (sessions 403; M-05).
 *
 * @param reasonCode which condition failed (NO_SUBSCRIPTION, TIER_TOO_LOW, LICENSE_EXPIRED,
 *                   REGION_BLOCKED, SESSION_LIMIT)
 * @param message    the user-facing message
 */
public record DenialResponse(String reasonCode, String message) {
}
