package com.gameflix.subscription;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code DELETE /api/v1/internal/users/{userId}/data}: Auth's anonymization job removes a deleted
 * account's play sessions and overrides here.
 *
 * <p>Where it sits: SecurityConfig lets only a SERVICE token through on {@code /api/v1/internal/**}
 * (D-71; USER and ADMIN get 403); then <b>controller</b> → {@link UserDataService}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6.
 */
// @RestController: the return values become the responses.
@RestController
public class InternalUserDataController {

    private final UserDataService userDataService;

    /** @param userDataService deletes the rows */
    public InternalUserDataController(UserDataService userDataService) {
        this.userDataService = userDataService;
    }

    /**
     * @param caller the SERVICE token's identity
     * @param userId the account being anonymized (from the path)
     * @return 204; 403 when the path and the token name different users
     */
    // @DeleteMapping: handles DELETE. @PathVariable: takes {userId} from the URL.
    // @AuthenticationPrincipal: the identity built from the SERVICE token.
    @DeleteMapping("/api/v1/internal/users/{userId}/data")
    public ResponseEntity<Void> deleteUserData(@AuthenticationPrincipal CurrentUser caller,
                                               @PathVariable Long userId) {
        // SECURITY: a SERVICE token is minted for one user (its subject, D-71) and may delete that
        // user's rows only (run 24 review).
        if (!userId.equals(caller.userId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        userDataService.deleteUserData(userId);
        return ResponseEntity.noContent().build();
    }
}
