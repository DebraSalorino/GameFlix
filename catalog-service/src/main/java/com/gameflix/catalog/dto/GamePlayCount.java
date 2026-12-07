package com.gameflix.catalog.dto;

/**
 * One game's total plays over all profiles (built by {@code PlayHistoryRepository.totalPlaysPerGame}).
 *
 * @param gameId     the game
 * @param totalPlays the sum of its play counts
 */
public record GamePlayCount(Long gameId, Long totalPlays) {
}
