package com.gameflix.catalog;

import com.gameflix.catalog.dto.CatalogExportResponse;
import com.gameflix.catalog.dto.ExportFavorite;
import com.gameflix.catalog.dto.ExportPlay;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Catalog's part of a user's data export: the favorites and play history of every profile.
 *
 * <p>Where it sits: Auth's {@code DataExportService} → {@link CatalogExportController} (with the
 * user's own token) → <b>CatalogExportService</b> → the two repositories.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 ({@code GET /api/v1/me/export}; REQ-DAT-001 to 003).
 */
// @Service: Spring creates one shared instance and gives it to the controller.
@Service
public class CatalogExportService {

    private final FavoriteRepository favoriteRepository;
    private final PlayHistoryRepository playHistoryRepository;

    /**
     * @param favoriteRepository    the favorites
     * @param playHistoryRepository the play history
     */
    public CatalogExportService(FavoriteRepository favoriteRepository, PlayHistoryRepository playHistoryRepository) {
        this.favoriteRepository = favoriteRepository;
        this.playHistoryRepository = playHistoryRepository;
    }

    /**
     * @param user the caller, from the token
     * @return the caller's favorites and play history, every profile
     */
    public CatalogExportResponse exportFor(CurrentUser user) {
        // SECURITY: only the token's own account; no profile needs to be selected, because the
        // export covers every profile of the account.
        List<ExportFavorite> favorites = new ArrayList<>();
        for (Favorite favorite : favoriteRepository.findByUserIdOrderByCreatedAtDesc(user.userId())) {
            favorites.add(new ExportFavorite(favorite.getProfileId(), favorite.getGameId(), favorite.getCreatedAt()));
        }
        List<ExportPlay> plays = new ArrayList<>();
        for (PlayHistory play : playHistoryRepository.findByUserIdOrderByLastPlayedAtDesc(user.userId())) {
            plays.add(new ExportPlay(play.getProfileId(), play.getGameId(), play.getFirstPlayedAt(),
                    play.getLastPlayedAt(), play.getPlayCount()));
        }
        return new CatalogExportResponse(favorites, plays);
    }
}
