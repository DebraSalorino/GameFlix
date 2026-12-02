package com.gameflix.subscription;

/**
 * Why a play request was refused. One code per condition of the access decision, in the order
 * {@link EntitlementService} checks them.
 *
 * <p>Where it sits: carried by {@link PlayDeniedException} and returned in the 403 body
 * {@code {"reasonCode","message"}}; the frontend picks its link from it.
 *
 * <p>Satisfies docs/SPEC.md section 7, "Access decision" (M-05).
 */
public enum ReasonCode {
    NO_SUBSCRIPTION,
    TIER_TOO_LOW,
    LICENSE_EXPIRED,
    REGION_BLOCKED,
    SESSION_LIMIT
}
