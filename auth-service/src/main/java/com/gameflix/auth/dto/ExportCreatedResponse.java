package com.gameflix.auth.dto;

import java.time.Instant;

/**
 * The answer to {@code POST /api/v1/users/me/exports} (docs/SPEC-R2.md section 4.6). The token is
 * shown this once; only its hash is stored.
 *
 * @param exportId      the export's id
 * @param downloadToken the secret part of the download link (43 characters)
 * @param expiresAt     when the link stops working (7 days)
 */
public record ExportCreatedResponse(Long exportId, String downloadToken, Instant expiresAt) {
}
