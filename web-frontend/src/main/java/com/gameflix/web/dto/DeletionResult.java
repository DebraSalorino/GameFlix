package com.gameflix.web.dto;

import java.time.Instant;

/**
 * Auth's answer to a deletion request (docs/SPEC-R2.md section 4.6).
 *
 * @param recoveryCode     the code that restores the account, shown once
 * @param recoverableUntil the last moment it works
 */
public record DeletionResult(String recoveryCode, Instant recoverableUntil) {
}
