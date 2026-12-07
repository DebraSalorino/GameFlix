package com.gameflix.auth;

import com.gameflix.auth.dto.ProfileRequest;
import com.gameflix.auth.dto.ProfileResponse;
import com.gameflix.auth.dto.SelectProfileRequest;
import com.gameflix.auth.dto.SelectProfileResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The profile endpoints under {@code /api/v1/accounts/{accountId}/profiles}.
 *
 * <p>Where it sits: Spring Security has checked the token (USER or ADMIN); then <b>controller</b>
 * → {@link ProfileService} → database. Rule failures become JSON in {@link GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.4 (REQ-ACC-032 to 037, 039).
 */
// @RestController: return values are written as JSON. @RequestMapping: the common path start;
// {accountId} is filled from the URL.
@RestController
@RequestMapping("/api/v1/accounts/{accountId}/profiles")
public class ProfileController {

    private final ProfileService profileService;

    /** @param profileService the profile rules */
    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    /**
     * Lists the account's profiles.
     *
     * @param accountId the account (from the path)
     * @param jwt       the verified token
     * @return 200 the profiles; 403 for another user's account
     */
    // @GetMapping: handles GET. @PathVariable: takes {accountId} from the URL.
    // @AuthenticationPrincipal: the token Spring Security verified.
    @GetMapping
    public List<ProfileResponse> list(@PathVariable Long accountId, @AuthenticationPrincipal Jwt jwt) {
        return profileService.list(accountId, callerId(jwt), callerRole(jwt));
    }

    /**
     * Creates a profile.
     *
     * @param accountId the account
     * @param jwt       the verified token
     * @param request   name and avatar
     * @return 201 the profile; 400, 403 or 409
     */
    // @PostMapping: handles POST. @RequestBody: the JSON body becomes the record.
    @PostMapping
    public ResponseEntity<ProfileResponse> create(@PathVariable Long accountId, @AuthenticationPrincipal Jwt jwt,
                                                  @RequestBody ProfileRequest request) {
        ProfileResponse created = profileService.create(accountId, callerId(jwt), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Renames a profile or changes its avatar.
     *
     * @param accountId the account
     * @param profileId the profile
     * @param jwt       the verified token
     * @param request   the new name and avatar
     * @return 200 the profile; 400, 403 or 404
     */
    // @PutMapping: handles PUT.
    @PutMapping("/{profileId}")
    public ProfileResponse update(@PathVariable Long accountId, @PathVariable Long profileId,
                                  @AuthenticationPrincipal Jwt jwt, @RequestBody ProfileRequest request) {
        return profileService.update(accountId, callerId(jwt), profileId, request);
    }

    /**
     * Deletes a profile (never the last one).
     *
     * @param accountId the account
     * @param profileId the profile
     * @param jwt       the verified token
     * @return 204; 403, 404 or 409
     */
    // @DeleteMapping: handles DELETE.
    @DeleteMapping("/{profileId}")
    public ResponseEntity<Void> delete(@PathVariable Long accountId, @PathVariable Long profileId,
                                       @AuthenticationPrincipal Jwt jwt) {
        // The user's own token goes on to Catalog, which deletes the profile's library first.
        profileService.delete(accountId, callerId(jwt), callerRole(jwt), profileId, jwt.getTokenValue());
        return ResponseEntity.noContent().build();
    }

    /**
     * Selects a profile for this sign-in.
     *
     * @param accountId the account
     * @param profileId the profile
     * @param jwt       the verified token
     * @param request   {@code {"refreshToken"}}
     * @return 200 {@code {"token","expiresIn"}}; 401 for a bad refresh token; 403 or 404
     */
    @PostMapping("/{profileId}/select")
    public SelectProfileResponse select(@PathVariable Long accountId, @PathVariable Long profileId,
                                        @AuthenticationPrincipal Jwt jwt, @RequestBody SelectProfileRequest request) {
        return profileService.select(accountId, callerId(jwt), profileId, request.refreshToken());
    }

    /**
     * @param jwt the verified token
     * @return its user id ({@code sub})
     */
    private Long callerId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    /**
     * @param jwt the verified token
     * @return its role (USER or ADMIN)
     */
    private String callerRole(Jwt jwt) {
        return jwt.getClaimAsString("role");
    }
}
