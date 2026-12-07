package com.gameflix.catalog;

import com.gameflix.catalog.dto.FavoriteResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The favorites endpoints under {@code /api/v1/favorites}.
 *
 * <p>Where it sits: Spring Security has checked the token (USER or ADMIN) and turned it into a
 * {@link CurrentUser}; then <b>controller</b> → {@link FavoriteService} → database.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.2 (REQ-CAT-012, 013).
 */
// @RestController: return values are written as JSON. @RequestMapping: the common path start.
@RestController
@RequestMapping("/api/v1/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    /** @param favoriteService the favorites rules */
    public FavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    /**
     * @param user the caller (rule E-1: read from the token once, in SecurityConfig)
     * @return 200 the selected profile's favorites; 409 without a profile
     */
    // @GetMapping: handles GET. @AuthenticationPrincipal: the CurrentUser built from the token.
    @GetMapping
    public List<FavoriteResponse> list(@AuthenticationPrincipal CurrentUser user) {
        return favoriteService.list(user);
    }

    /**
     * @param gameId the game (from the path)
     * @param user   the caller
     * @return 204; 404 for a game that is not visible; 409 without a profile
     */
    // @PutMapping: handles PUT. @PathVariable: takes {gameId} from the URL.
    @PutMapping("/{gameId}")
    public ResponseEntity<Void> add(@PathVariable Long gameId, @AuthenticationPrincipal CurrentUser user) {
        favoriteService.add(user, gameId);
        return ResponseEntity.noContent().build();
    }

    /**
     * @param gameId the game
     * @param user   the caller
     * @return 204 (also when it was not a favorite); 409 without a profile
     */
    // @DeleteMapping: handles DELETE.
    @DeleteMapping("/{gameId}")
    public ResponseEntity<Void> remove(@PathVariable Long gameId, @AuthenticationPrincipal CurrentUser user) {
        favoriteService.remove(user, gameId);
        return ResponseEntity.noContent().build();
    }
}
