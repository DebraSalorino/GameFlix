package com.gameflix.subscription.dto;

/**
 * One line of the access explanation (run 34): one of the five conditions of docs/SPEC.md
 * section 7, whether it passes, and one line saying why.
 *
 * @param key    SUBSCRIPTION, PLAN, AVAILABILITY, REGION or SESSIONS
 * @param passed true when this condition allows playing
 * @param detail for example "Premium covers this game"
 */
public record AccessCondition(String key, boolean passed, String detail) {
}
