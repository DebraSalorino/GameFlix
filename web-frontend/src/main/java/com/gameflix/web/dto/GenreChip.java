package com.gameflix.web.dto;

/**
 * One genre filter link on the catalog page ("All", "Action", ...; run 33, DESIGN.md "Chips").
 *
 * @param label    the text on the chip
 * @param url      the catalog address with this genre (and the same tier and region)
 * @param selected true for the genre in use ("All" when none), marked aria-current="true"
 */
public record GenreChip(String label, String url, boolean selected) {
}
