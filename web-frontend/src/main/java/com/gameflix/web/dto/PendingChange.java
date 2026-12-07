package com.gameflix.web.dto;

import java.time.Instant;

/**
 * A downgrade scheduled for the end of the period (docs/SPEC-R2.md section 7.5).
 *
 * @param planName    the plan it will switch to
 * @param effectiveAt when
 */
public record PendingChange(String planName, Instant effectiveAt) {
}
