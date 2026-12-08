package com.gameflix.auth;

import com.gameflix.auth.dto.DeletionRequest;
import com.gameflix.auth.dto.DeletionResponse;
import com.gameflix.auth.dto.MessageResponse;
import com.gameflix.auth.dto.RecoveryRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Deleting an account (signed in) and restoring it with the recovery code (no sign-in possible).
 *
 * <p>Where it sits: {@link SecurityConfig} needs a token for the deletion and lets recovery through;
 * then <b>controller</b> → {@link AccountDeletionService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6.
 */
// @RestController: the return values become JSON.
@RestController
public class AccountDeletionController {

    private final AccountDeletionService accountDeletionService;

    /** @param accountDeletionService the deletion rules */
    public AccountDeletionController(AccountDeletionService accountDeletionService) {
        this.accountDeletionService = accountDeletionService;
    }

    /**
     * @param jwt     the caller's token; its subject is the account, and it is forwarded to Subscription
     * @param request the password and the username typed again
     * @return 200 {@code {"recoveryCode","recoverableUntil"}}; 400; 409; 503
     */
    // @PostMapping: handles POST. @AuthenticationPrincipal: the verified token.
    // @Valid @RequestBody: read the JSON body and check its rules.
    @PostMapping("/api/v1/users/me/deletion")
    public DeletionResponse requestDeletion(@AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody DeletionRequest request) {
        // SECURITY: the account is the token's subject; nothing in the body can name another.
        return accountDeletionService.requestDeletion(Long.parseLong(jwt.getSubject()), jwt.getTokenValue(), request);
    }

    /**
     * @param request the username and the recovery code
     * @return 200 {@code {"message":"Your account has been restored. Sign in to continue."}}; 400
     */
    @PostMapping("/api/v1/account-recovery")
    public MessageResponse recover(@Valid @RequestBody RecoveryRequest request) {
        return new MessageResponse(accountDeletionService.recover(request));
    }
}
