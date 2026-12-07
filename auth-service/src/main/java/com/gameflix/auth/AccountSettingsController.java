package com.gameflix.auth;

import com.gameflix.auth.dto.ChangePasswordRequest;
import com.gameflix.auth.dto.MarketingConsentRequest;
import com.gameflix.auth.dto.MarketingConsentResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in user's own settings: {@code PUT /api/v1/users/me/password} and
 * {@code PUT /api/v1/users/me/marketing-consent}.
 *
 * <p>Where it sits: Spring Security has checked the token (USER or ADMIN); then <b>controller</b> →
 * {@link AccountSettingsService} → database. Errors become JSON in {@link GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.3 and 4.5.
 */
// @RestController: return values are written as JSON.
@RestController
public class AccountSettingsController {

    private final AccountSettingsService accountSettingsService;

    /** @param accountSettingsService changes passwords and consent */
    public AccountSettingsController(AccountSettingsService accountSettingsService) {
        this.accountSettingsService = accountSettingsService;
    }

    /**
     * Changes the caller's password and signs them out of every device.
     *
     * @param jwt     the verified token (its {@code sub} is the user id)
     * @param request current and new password
     * @return 204; 400 "Current password is incorrect" or a validation error
     */
    // @PutMapping: handles PUT. @AuthenticationPrincipal: the token Spring Security verified.
    // @Valid @RequestBody: build the record from the JSON body and check its rules (failure → 400).
    @PutMapping("/api/v1/users/me/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        accountSettingsService.changePassword(Long.parseLong(jwt.getSubject()),
                request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    /**
     * Gives or withdraws the caller's marketing consent.
     *
     * @param jwt     the verified token
     * @param request {@code {"granted":true|false}}
     * @return 200 {@code {"granted","changedAt","policyVersion"}}
     */
    @PutMapping("/api/v1/users/me/marketing-consent")
    public MarketingConsentResponse setMarketingConsent(@AuthenticationPrincipal Jwt jwt,
                                                        @Valid @RequestBody MarketingConsentRequest request) {
        return accountSettingsService.setMarketingConsent(Long.parseLong(jwt.getSubject()),
                jwt.getClaimAsString("role"), request.granted());
    }
}
