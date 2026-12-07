package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * A plan change scheduled for the end of the period (docs/SPEC-R2.md sections 7.2 and 7.5). Always
 * null until plan changes are built (run 17).
 *
 * @param planName    the plan it will switch to
 * @param effectiveAt when it switches
 */
public record PendingChangeResponse(String planName, Instant effectiveAt) {
}
