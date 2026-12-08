package com.gameflix.catalog.dto;

import java.util.List;

/**
 * Catalog's part of a user's data export: {@code GET /api/v1/me/export} (docs/SPEC-R2.md 4.6).
 *
 * @param favorites   every favorite of every profile, newest first
 * @param playHistory every play-history row of every profile, most recent first
 */
public record CatalogExportResponse(List<ExportFavorite> favorites, List<ExportPlay> playHistory) {
}
