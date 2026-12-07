package com.gameflix.auth;

import com.gameflix.auth.dto.ProfileRequest;
import com.gameflix.auth.dto.ProfileResponse;
import com.gameflix.auth.dto.SelectProfileResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The profile rules: at most five per account, never fewer than one, names of 1 to 30
 * characters, eight preset avatars, and only the account's own user may change them.
 *
 * <p>Where it sits: {@link ProfileController} → <b>ProfileService</b> → {@link ProfileRepository};
 * {@link AuthService} also calls it to create the first profile at registration and to find the
 * single profile at login.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.4 (REQ-ACC-032 to 037, 039, 040).
 */
// @Service: Spring creates one shared instance and injects it where needed.
@Service
public class ProfileService {

    /** The most profiles one account may have (REQ-ACC-032). */
    public static final int MAX_PROFILES = 5;

    /** The avatar a new account's first profile gets. */
    public static final String DEFAULT_AVATAR = "avatar-1";

    // The preset avatars (SPEC-R2 4.4); there are no image files, the frontend draws them.
    private static final Set<String> AVATARS = Set.of(
            "avatar-1", "avatar-2", "avatar-3", "avatar-4", "avatar-5", "avatar-6", "avatar-7", "avatar-8");

    // The longest profile name, the size of the name column.
    private static final int MAX_NAME_LENGTH = 30;

    private final ProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final TokenService tokenService;
    private final AuditService auditService;
    private final Clock clock;
    private final CatalogClient catalogClient;

    /**
     * @param profileRepository   stores profiles
     * @param userRepository      loads (and locks) the account
     * @param refreshTokenService remembers the selected profile on a refresh token
     * @param tokenService        signs the access token with {@code profileId}
     * @param auditService        records deleted profiles
     * @param clock               the time source
     * @param catalogClient       deletes a profile's library in Catalog first (run 14)
     */
    public ProfileService(ProfileRepository profileRepository, UserRepository userRepository,
                          RefreshTokenService refreshTokenService, TokenService tokenService,
                          AuditService auditService, Clock clock, CatalogClient catalogClient) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.tokenService = tokenService;
        this.auditService = auditService;
        this.clock = clock;
        this.catalogClient = catalogClient;
    }

    /**
     * Creates a new account's first profile, named after its username (SPEC-R2 4.4).
     *
     * @param user the just-saved account
     * @return the saved profile
     */
    public Profile createDefault(User user) {
        // A username may be longer than a profile name; keep the first 30 characters.
        String name = user.getUsername();
        if (name.length() > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH);
        }
        return profileRepository.save(new Profile(user.getId(), name, DEFAULT_AVATAR, clock.instant()));
    }

    /**
     * The profile to put in the login token: only when there is no choice to make (REQ-ACC-040).
     *
     * @param userId the account
     * @return the id of its only profile, or null when it has none or several
     */
    public Long singleProfileId(Long userId) {
        List<Profile> profiles = profileRepository.findByUserIdOrderByIdAsc(userId);
        if (profiles.size() == 1) {
            return profiles.get(0).getId();
        }
        return null;
    }

    /**
     * @param userId an account
     * @return how many profiles it has (for {@code GET /api/users/me})
     */
    public long countProfiles(Long userId) {
        return profileRepository.countByUserId(userId);
    }

    /**
     * Lists an account's profiles.
     *
     * @param accountId  the account in the path
     * @param callerId   the token's user id
     * @param callerRole the token's role
     * @return the profiles, oldest first
     */
    public List<ProfileResponse> list(Long accountId, Long callerId, String callerRole) {
        // An administrator may look at any account's profiles (SPEC-R2 4.4: "that account, or ADMIN").
        if (!"ADMIN".equals(callerRole)) {
            requireOwnAccount(accountId, callerId);
        }
        List<ProfileResponse> result = new ArrayList<>();
        for (Profile profile : profileRepository.findByUserIdOrderByIdAsc(accountId)) {
            result.add(ProfileResponse.from(profile));
        }
        return result;
    }

    /**
     * Adds a profile, up to five.
     *
     * @param accountId the account in the path
     * @param callerId  the token's user id
     * @param request   name and avatar
     * @return the new profile
     */
    // @Transactional: the count and the insert happen in one transaction, holding the account's lock.
    @Transactional
    public ProfileResponse create(Long accountId, Long callerId, ProfileRequest request) {
        requireOwnAccount(accountId, callerId);
        String name = checkedName(request.name());
        String avatarId = checkedAvatar(request.avatarId());

        // Lock the account row so two parallel requests cannot both see "four" and make six.
        lockAccount(accountId);
        if (profileRepository.countByUserId(accountId) >= MAX_PROFILES) {
            throw new ProfileException(HttpStatus.CONFLICT, "An account can have up to five profiles");
        }

        Profile saved = profileRepository.save(new Profile(accountId, name, avatarId, clock.instant()));
        return ProfileResponse.from(saved);
    }

    /**
     * Renames a profile or changes its avatar; its id and everything linked to it stay.
     *
     * @param accountId the account in the path
     * @param callerId  the token's user id
     * @param profileId the profile
     * @param request   the new name and avatar
     * @return the changed profile
     */
    // @Transactional: read and save in one transaction, so a parallel delete gives 404, not 500.
    @Transactional
    public ProfileResponse update(Long accountId, Long callerId, Long profileId, ProfileRequest request) {
        requireOwnAccount(accountId, callerId);
        String name = checkedName(request.name());
        String avatarId = checkedAvatar(request.avatarId());

        Profile profile = findOwnProfile(accountId, profileId);
        profile.update(name, avatarId);
        return ProfileResponse.from(profileRepository.save(profile));
    }

    /**
     * Deletes a profile, but never the last one.
     *
     * @param accountId  the account in the path
     * @param callerId   the token's user id
     * @param callerRole the token's role (for the audit row)
     * @param profileId   the profile
     * @param accessToken the caller's own token, forwarded to Catalog (run 14)
     * @throws CatalogUnavailableException if Catalog cannot delete the library (→ 503; nothing deleted)
     */
    @Transactional
    public void delete(Long accountId, Long callerId, String callerRole, Long profileId, String accessToken) {
        requireOwnAccount(accountId, callerId);

        // Lock the account row so two parallel deletes cannot remove the last two together.
        lockAccount(accountId);
        Profile profile = findOwnProfile(accountId, profileId);
        if (profileRepository.countByUserId(accountId) <= 1) {
            throw new ProfileException(HttpStatus.CONFLICT, "You cannot delete your last profile");
        }

        // Catalog first: the profile's favorites and play history (SPEC-R2 4.4, REQ-ACC-035). If
        // this throws, nothing below runs and the transaction changes nothing.
        catalogClient.deleteProfileLibrary(accessToken, profileId);

        // Sign-ins that had chosen this profile go back to "no profile selected".
        refreshTokenService.clearSelectedProfile(accountId, profileId);
        profileRepository.delete(profile);

        // Audit (SPEC-R2 3.2: "profile deleted"); the name is kept as the "before" value.
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("name", profile.getName());
        auditService.record(new AuditActor(callerId, callerRole), "PROFILE_DELETED", "PROFILE",
                String.valueOf(profileId), AuditOutcome.SUCCESS, before, null);
    }

    /**
     * Selects a profile for one sign-in: remembers it on the refresh token and issues an access
     * token carrying {@code profileId}.
     *
     * @param accountId    the account in the path
     * @param callerId     the token's user id
     * @param profileId    the profile
     * @param refreshToken the sign-in's current refresh token
     * @return the new access token and its lifetime
     */
    // @Transactional + the account lock: a parallel delete of this profile waits (or runs first and
    // this answers 404), so a deleted profile is never stored on a sign-in (run 09 review).
    @Transactional
    public SelectProfileResponse select(Long accountId, Long callerId, Long profileId, String refreshToken) {
        requireOwnAccount(accountId, callerId);
        lockAccount(accountId);
        findOwnProfile(accountId, profileId);

        // SECURITY: the refresh token must be this account's, live and unused (else 401), so a
        // later refresh keeps the profile.
        refreshTokenService.selectProfile(refreshToken, accountId, profileId);

        User user = userRepository.findById(accountId)
                .orElseThrow(() -> new ProfileException(HttpStatus.NOT_FOUND, "Profile not found"));
        String token = tokenService.createAccessToken(user, profileId);
        return new SelectProfileResponse(token, tokenService.getTtlSeconds());
    }

    /**
     * SECURITY: only the account's own user may use these endpoints.
     *
     * @param accountId the account in the path
     * @param callerId  the token's user id
     */
    private void requireOwnAccount(Long accountId, Long callerId) {
        if (!accountId.equals(callerId)) {
            throw new ProfileException(HttpStatus.FORBIDDEN, "This account belongs to another user");
        }
    }

    /**
     * Locks the account's row until the transaction ends (and checks it still exists).
     *
     * @param accountId the account
     */
    private void lockAccount(Long accountId) {
        Optional<User> locked = userRepository.findByIdForUpdate(accountId);
        if (locked.isEmpty()) {
            throw new ProfileException(HttpStatus.NOT_FOUND, "Profile not found");
        }
    }

    /**
     * @param accountId the account
     * @param profileId the profile
     * @return the profile, if it belongs to the account (else 404)
     */
    private Profile findOwnProfile(Long accountId, Long profileId) {
        Optional<Profile> found = profileRepository.findByIdAndUserId(profileId, accountId);
        if (found.isEmpty()) {
            throw new ProfileException(HttpStatus.NOT_FOUND, "Profile not found");
        }
        return found.get();
    }

    /**
     * @param rawName the name as sent
     * @return the name without surrounding spaces, 1 to 30 characters (else 400)
     */
    private String checkedName(String rawName) {
        if (rawName == null) {
            throw new ProfileException(HttpStatus.BAD_REQUEST, "A profile name must be 1 to 30 characters");
        }
        String name = rawName.trim();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new ProfileException(HttpStatus.BAD_REQUEST, "A profile name must be 1 to 30 characters");
        }
        return name;
    }

    /**
     * @param avatarId the avatar as sent
     * @return the same id, if it is one of the eight (else 400)
     */
    private String checkedAvatar(String avatarId) {
        if (avatarId == null || !AVATARS.contains(avatarId)) {
            throw new ProfileException(HttpStatus.BAD_REQUEST, "Choose one of the avatars avatar-1 to avatar-8");
        }
        return avatarId;
    }
}
