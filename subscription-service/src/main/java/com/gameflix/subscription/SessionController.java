package com.gameflix.subscription;

import com.gameflix.subscription.dto.ActiveSessionResponse;
import com.gameflix.subscription.dto.HeartbeatResponse;
import com.gameflix.subscription.dto.StartSessionRequest;
import com.gameflix.subscription.dto.StartedSessionResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The play-session endpoints: start (the access decision), list, end. All need a token.
 *
 * <p>Where it sits: Spring Security has checked the token and built a {@link CurrentUser}; then
 * <b>controller</b> → {@link EntitlementService} → {@link CatalogClient} and repositories.
 *
 * <p>Satisfies docs/SPEC.md section 7 ({@code POST/GET /api/v1/sessions},
 * {@code DELETE /api/v1/sessions/{sessionId}}; M-05, M-06).
 */
@RestController
@RequestMapping("/api/v1/sessions")
public class SessionController {

    private final EntitlementService entitlementService;

    /** @param entitlementService the access decision and session rules */
    public SessionController(EntitlementService entitlementService) {
        this.entitlementService = entitlementService;
    }

    /**
     * Asks to play a game.
     *
     * @param user                the caller
     * @param authorizationHeader the caller's "Bearer ..." header, forwarded to Catalog
     * @param request             the game id
     * @return 201 with the session; 403 {@code {"reasonCode","message"}}; 404 unknown game;
     *         503 if Catalog cannot be reached
     */
    // @RequestHeader: take the Authorization header's value (already verified by Spring Security).
    @PostMapping
    public ResponseEntity<StartedSessionResponse> startSession(@AuthenticationPrincipal CurrentUser user,
                                                               @RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader,
                                                               @Valid @RequestBody StartSessionRequest request) {
        StartedSessionResponse session = entitlementService.startSession(user, request.gameId(), request.device(),
                authorizationHeader);
        return ResponseEntity.status(HttpStatus.CREATED).body(session);
    }

    /**
     * The caller's active sessions, newest first.
     *
     * @param user the caller
     * @return 200 with the sessions
     */
    @GetMapping
    public List<ActiveSessionResponse> listSessions(@AuthenticationPrincipal CurrentUser user) {
        return entitlementService.listActiveSessions(user);
    }

    /**
     * A heartbeat from the playing page (docs/SPEC-R2.md section 7.6): re-checks access and keeps
     * the session counted.
     *
     * @param user                the caller
     * @param authorizationHeader the caller's header, forwarded to Catalog
     * @param sessionId           the session
     * @return 200 {@code {"sessionId","lastSeenAt"}}; 403 with a reason code; 404; 409; 503
     */
    @PostMapping("/{sessionId}/heartbeat")
    public HeartbeatResponse heartbeat(@AuthenticationPrincipal CurrentUser user,
                                       @RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader,
                                       @PathVariable Long sessionId) {
        return entitlementService.heartbeat(user, sessionId, authorizationHeader);
    }

    /**
     * Ends all of the caller's open sessions (docs/SPEC-R2.md section 7.6).
     *
     * @param user the caller
     * @return 204
     */
    @DeleteMapping
    public ResponseEntity<Void> endAllSessions(@AuthenticationPrincipal CurrentUser user) {
        entitlementService.endAllSessions(user);
        return ResponseEntity.noContent().build();
    }

    /**
     * Ends one of the caller's sessions.
     *
     * @param user      the caller
     * @param sessionId the id from the path
     * @return 204 No Content; 403 if not the owner; 404 if missing
     */
    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> endSession(@AuthenticationPrincipal CurrentUser user, @PathVariable Long sessionId) {
        entitlementService.endSession(user, sessionId);
        return ResponseEntity.noContent().build();
    }
}
