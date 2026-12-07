package com.gameflix.auth.dto;

import com.gameflix.auth.Profile;

/**
 * One profile as the API shows it (docs/SPEC-R2.md section 4.4).
 *
 * @param profileId the profile's id
 * @param name      its name
 * @param avatarId  its avatar
 */
public record ProfileResponse(Long profileId, String name, String avatarId) {

    /**
     * @param profile a stored profile
     * @return its API form
     */
    public static ProfileResponse from(Profile profile) {
        return new ProfileResponse(profile.getId(), profile.getName(), profile.getAvatarId());
    }
}
