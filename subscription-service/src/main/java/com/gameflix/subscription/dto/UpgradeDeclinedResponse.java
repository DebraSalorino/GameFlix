package com.gameflix.subscription.dto;

/**
 * Answer of an upgrade whose simulated payment was declined (docs/SPEC-R2.md section 7.5).
 *
 * @param status  always "DECLINED"
 * @param message "Your upgrade was not completed. Your plan has not changed."
 */
public record UpgradeDeclinedResponse(String status, String message) {
}
