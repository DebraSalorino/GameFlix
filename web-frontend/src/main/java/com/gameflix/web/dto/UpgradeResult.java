package com.gameflix.web.dto;

/**
 * The part of an upgrade answer the page needs: "DECLINED" with a message, or the subscription's
 * status (for example "ACTIVE") when it was paid (docs/SPEC-R2.md section 7.5).
 *
 * @param status  "DECLINED", or the subscription's status
 * @param message the decline message, or null
 */
public record UpgradeResult(String status, String message) {
}
