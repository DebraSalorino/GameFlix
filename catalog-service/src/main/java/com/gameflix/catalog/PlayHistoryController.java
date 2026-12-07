package com.gameflix.catalog;

import com.gameflix.catalog.dto.PlayHistoryRequest;
import com.gameflix.catalog.dto.PlayHistoryResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Play history ({@code /api/v1/play-history}) and the library delete for a profile
 * ({@code /api/v1/profiles/{profileId}/library}).
 *
 * <p>Where it sits: Spring Security has checked the token (USER or ADMIN) and built a
 * {@link CurrentUser}; then <b>controller</b> → {@link PlayHistoryService} → database.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 6.3 and 6.5.
 */
// @RestController: return values are written as JSON.
@RestController
public class PlayHistoryController {

    private final PlayHistoryService playHistoryService;

    /** @param playHistoryService the play-history rules */
    public PlayHistoryController(PlayHistoryService playHistoryService) {
        this.playHistoryService = playHistoryService;
    }

    /**
     * Counts one play.
     *
     * @param request {@code {"gameId"}}
     * @param user    the caller (rule E-1)
     * @return 204; 404 unknown game; 409 without a profile
     */
    // @PostMapping: handles POST. @RequestBody: the JSON body becomes the record.
    // @AuthenticationPrincipal: the CurrentUser built from the token.
    @PostMapping("/api/v1/play-history")
    public ResponseEntity<Void> recordPlay(@RequestBody PlayHistoryRequest request,
                                           @AuthenticationPrincipal CurrentUser user) {
        playHistoryService.recordPlay(user, request.gameId());
        return ResponseEntity.noContent().build();
    }

    /**
     * @param user the caller
     * @return 200 the selected profile's history; 409 without a profile
     */
    // @GetMapping: handles GET.
    @GetMapping("/api/v1/play-history")
    public List<PlayHistoryResponse> list(@AuthenticationPrincipal CurrentUser user) {
        return playHistoryService.list(user);
    }

    /**
     * Deletes a profile's favorites and history within the caller's account.
     *
     * @param profileId the profile (from the path)
     * @param user      the caller
     * @return 204, even when there was nothing
     */
    // @DeleteMapping: handles DELETE. @PathVariable: takes {profileId} from the URL.
    @DeleteMapping("/api/v1/profiles/{profileId}/library")
    public ResponseEntity<Void> deleteLibrary(@PathVariable Long profileId, @AuthenticationPrincipal CurrentUser user) {
        playHistoryService.deleteLibrary(user, profileId);
        return ResponseEntity.noContent().build();
    }
}
