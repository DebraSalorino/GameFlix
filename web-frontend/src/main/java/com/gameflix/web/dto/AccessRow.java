package com.gameflix.web.dto;

/**
 * One line of the game page's "Your access" checklist (run 35, DESIGN.md "Access checklist").
 *
 * @param label  Subscription, Plan, Availability, Region or Sessions
 * @param passed true shows a check and "Passed", false a cross and "Not met"
 * @param detail the line from Subscription, for example "Premium covers this game"
 */
public record AccessRow(String label, boolean passed, String detail) {
}
