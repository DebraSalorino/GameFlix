package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * The home page's rows from Catalog's {@code GET /api/v1/games/rows} (run 31, D-120; shown from
 * run 33).
 *
 * @param featured    the hero's game: the first leaving-soon game, else the newest (may be null)
 * @param newest      "New on GameFlix", newest first
 * @param leavingSoon "Last chance to play", the soonest licence end first
 * @param popular     "Popular on GameFlix"
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GameRows(GameSummary featured, List<GameSummary> newest, List<GameSummary> leavingSoon,
                       List<GameSummary> popular) {
}
