package com.gameflix.auth;

import com.gameflix.auth.dto.RefreshTokenRequest;
import com.gameflix.auth.dto.TokenResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The two refresh-token endpoints: exchange a refresh token for new tokens, and sign out.
 *
 * <p>Where it sits: both paths are public in {@link SecurityConfig} (the refresh token is the
 * credential); then <b>controller</b> → {@link AuthService} → {@link RefreshTokenService} →
 * {@code refresh_token}. A rejected token becomes 401 in {@link GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 (REQ-SEC-003 to 005; ADR-006).
 */
// @RestController: return values are written as JSON.
@RestController
public class RefreshController {

    private final AuthService authService;

    /** @param authService rotates and revokes refresh tokens */
    public RefreshController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * Exchanges a refresh token for a new access token and a new refresh token (same family).
     *
     * @param request the refresh token
     * @return 200 with the same body as a login; 401 {@code {"message":"Please sign in again"}}
     *         for an unknown, expired, revoked or reused token
     */
    // @PostMapping: handles POST /api/v1/auth/refresh. @RequestBody: build the record from the JSON.
    @PostMapping("/api/v1/auth/refresh")
    // required = false: an empty body arrives as null and gets the same 401 as a wrong token.
    public TokenResponse refresh(@RequestBody(required = false) RefreshTokenRequest request) {
        String refreshToken = null;
        if (request != null) {
            refreshToken = request.refreshToken();
        }
        return authService.refresh(refreshToken);
    }

    /**
     * Signs out by revoking the refresh token's family.
     *
     * @param request the refresh token (unknown or missing is fine)
     * @return 204 No Content, always
     */
    @PostMapping("/api/v1/auth/logout")
    public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshTokenRequest request) {
        // An empty body revokes nothing but is still a successful sign-out (204).
        if (request != null) {
            authService.logout(request.refreshToken());
        }
        return ResponseEntity.noContent().build();
    }
}
