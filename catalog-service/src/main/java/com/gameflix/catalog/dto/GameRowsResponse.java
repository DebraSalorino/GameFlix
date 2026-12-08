package com.gameflix.catalog.dto;

import java.util.List;

/**
 * The catalog home page's rows, from {@code GET /api/v1/games/rows} (run 31, D-120;
 * docs/design/DESIGN.md "Page layouts"). One call gives the page everything above "All games".
 *
 * <p>Where it sits: built by {@code GameService.rows} and returned by {@code GameController}.
 *
 * @param featured    the hero game: the visible game leaving soonest, else the newest, else null
 * @param newest      "New on GameFlix": up to 12 visible games, newest release first
 * @param leavingSoon "Last chance to play": up to 12 leaving-soon games, soonest end first
 * @param popular     "Popular on GameFlix": up to 12 games, most played first
 */
public record GameRowsResponse(
        GameSummaryResponse featured,
        List<GameSummaryResponse> newest,
        List<GameSummaryResponse> leavingSoon,
        List<GameSummaryResponse> popular) {
}
