package com.gameflix.auth.dto;

/**
 * Body of creating or changing a profile: {@code {"name","avatarId"}}. The rules (name 1 to 30
 * characters after trimming, avatar avatar-1 to avatar-8) are checked in
 * {@link com.gameflix.auth.ProfileService}, so every refusal has one plain message.
 *
 * @param name     the profile's name
 * @param avatarId one of avatar-1 to avatar-8
 */
public record ProfileRequest(String name, String avatarId) {
}
