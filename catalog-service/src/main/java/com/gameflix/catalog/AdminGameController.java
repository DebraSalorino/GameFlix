package com.gameflix.catalog;

import com.gameflix.catalog.dto.AdminGameDetail;
import com.gameflix.catalog.dto.AdminGamePageResponse;
import com.gameflix.catalog.dto.AdminGameRequest;
import com.gameflix.catalog.dto.ErrorResponse;
import com.gameflix.catalog.dto.GameStatusRequest;
import com.gameflix.catalog.dto.TierEntryRequest;
import com.gameflix.catalog.dto.TierEntryResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The administrator's catalog endpoints under {@code /api/v1/admin/}.
 *
 * <p>Where it sits: Spring Security lets only ADMIN tokens reach {@code /api/v1/admin/**} (rule
 * E-7; a USER token gets 403); then <b>controller</b> → {@link AdminGameService} → database.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.6 (REQ-ADM-002, 003, 007 to 016).
 */
// @RestController: return values are written as JSON. @RequestMapping: the common path start.
// (Spring checks @Min/@Max on page and size itself and answers 400 when they are broken.)
@RestController
@RequestMapping("/api/v1/admin")
public class AdminGameController {

    private final AdminGameService adminGameService;

    /** @param adminGameService the catalog management rules */
    public AdminGameController(AdminGameService adminGameService) {
        this.adminGameService = adminGameService;
    }

    /**
     * @param page the page, from 0
     * @param size games per page, 1 to 50
     * @return 200 every game in every status, newest first
     */
    // @RequestParam(defaultValue): the query parameter is optional. @Min/@Max: allowed range.
    @GetMapping("/games")
    public AdminGamePageResponse listGames(@RequestParam(defaultValue = "0") @Min(0) int page,
                                           @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return adminGameService.listGames(page, size);
    }

    /**
     * @param gameId the game (from the path)
     * @return 200 the full record with its tier schedule; 404
     */
    // @PathVariable: takes {gameId} from the URL.
    @GetMapping("/games/{gameId}")
    public AdminGameDetail getGame(@PathVariable Long gameId) {
        return adminGameService.getGame(gameId);
    }

    /**
     * @param admin   the administrator (from the token)
     * @param request the game's fields
     * @return 201 the new DRAFT game; 400; 409 slug in use
     */
    // @AuthenticationPrincipal: the CurrentUser built from the token. @Valid @RequestBody: the JSON
    // body becomes the record and its rules are checked (failure → 400 with the fields).
    @PostMapping("/games")
    public ResponseEntity<AdminGameDetail> createGame(@AuthenticationPrincipal CurrentUser admin,
                                                      @Valid @RequestBody AdminGameRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminGameService.createGame(admin, request));
    }

    /**
     * @param admin   the administrator
     * @param gameId  the game
     * @param request the new fields
     * @return 200 the game; 400; 404; 409
     */
    @PutMapping("/games/{gameId}")
    public AdminGameDetail updateGame(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long gameId,
                                      @Valid @RequestBody AdminGameRequest request) {
        return adminGameService.updateGame(admin, gameId, request);
    }

    /**
     * @param admin   the administrator
     * @param gameId  the game
     * @param request {@code {"status":"DRAFT"|"PUBLISHED"|"ARCHIVED"}}
     * @return 200 the game; 400; 404
     */
    @PostMapping("/games/{gameId}/status")
    public AdminGameDetail changeStatus(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long gameId,
                                        @Valid @RequestBody GameStatusRequest request) {
        return adminGameService.changeStatus(admin, gameId, request.status());
    }

    /**
     * @param admin  the administrator
     * @param gameId the game
     * @return 200 the game, its license ended now; 404
     */
    @PostMapping("/games/{gameId}/delist")
    public AdminGameDetail delist(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long gameId) {
        return adminGameService.delist(admin, gameId);
    }

    /**
     * Games are never deleted (REQ-ADM-012): the endpoint exists only to say so.
     *
     * @param gameId the game (unused)
     * @return 405 {@code {"message":"Games cannot be deleted. Archive the game instead."}}
     */
    @DeleteMapping("/games/{gameId}")
    public ResponseEntity<ErrorResponse> deleteGame(@PathVariable Long gameId) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ErrorResponse("Games cannot be deleted. Archive the game instead."));
    }

    /**
     * @param admin   the administrator
     * @param gameId  the game
     * @param request {@code {"tierRank","effectiveFrom"}} with a future moment
     * @return 201 the new entry; 400; 404
     */
    @PostMapping("/games/{gameId}/tier-schedule")
    public ResponseEntity<TierEntryResponse> addTierEntry(@AuthenticationPrincipal CurrentUser admin,
                                                          @PathVariable Long gameId,
                                                          @Valid @RequestBody TierEntryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminGameService.addTierEntry(admin, gameId, request));
    }

    /**
     * @param admin   the administrator
     * @param entryId the entry
     * @param request the new tier and moment
     * @return 200 the entry; 400; 404; 409 already in effect
     */
    @PutMapping("/tier-schedule/{entryId}")
    public TierEntryResponse updateTierEntry(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long entryId,
                                             @Valid @RequestBody TierEntryRequest request) {
        return adminGameService.updateTierEntry(admin, entryId, request);
    }

    /**
     * @param admin   the administrator
     * @param entryId the entry
     * @return 204; 404; 409 already in effect
     */
    @DeleteMapping("/tier-schedule/{entryId}")
    public ResponseEntity<Void> deleteTierEntry(@AuthenticationPrincipal CurrentUser admin, @PathVariable Long entryId) {
        adminGameService.deleteTierEntry(admin, entryId);
        return ResponseEntity.noContent().build();
    }
}
