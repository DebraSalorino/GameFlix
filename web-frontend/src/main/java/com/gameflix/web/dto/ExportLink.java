package com.gameflix.web.dto;

import java.time.Instant;

/**
 * Auth's answer to a data export request (docs/SPEC-R2.md section 4.6).
 *
 * @param exportId      the export's id
 * @param downloadToken the secret part of the one-time link
 * @param expiresAt     when the link stops working
 */
public record ExportLink(Long exportId, String downloadToken, Instant expiresAt) {
}
