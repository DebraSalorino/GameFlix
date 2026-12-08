package com.gameflix.auth.dto;

import java.time.Instant;

/**
 * The answer to a deletion request: the recovery code, shown this once (only its hash is stored).
 *
 * @param recoveryCode     for example "K7QPM-2M9XA-RT4NB-8HZWE"
 * @param recoverableUntil the last moment the code restores the account
 */
public record DeletionResponse(String recoveryCode, Instant recoverableUntil) {
}
