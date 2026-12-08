package com.gameflix.subscription;

import org.springframework.http.ResponseEntity;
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
     * @param userId the account being anonymized (from the path)
     * @return 204
     */
    // @DeleteMapping: handles DELETE. @PathVariable: takes {userId} from the URL.
    @DeleteMapping("/api/v1/internal/users/{userId}/data")
    public ResponseEntity<Void> deleteUserData(@PathVariable Long userId) {
        userDataService.deleteUserData(userId);
        return ResponseEntity.noContent().build();
    }
}
