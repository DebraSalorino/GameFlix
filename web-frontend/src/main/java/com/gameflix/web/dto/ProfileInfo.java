package com.gameflix.web.dto;

import java.util.Locale;

/**
 * One profile as the Auth Service lists it, {@code GET /api/v1/accounts/{id}/profiles}
 * (docs/SPEC-R2.md section 4.4).
 *
 * @param profileId the profile's id
 * @param name      its name
 * @param avatarId  avatar-1 to avatar-8 (a CSS class of the same name gives its colour)
 */
public record ProfileInfo(Long profileId, String name, String avatarId) {

    /**
     * The letter shown inside the avatar circle (SPEC-R2 8.2: "coloured circles with the
     * profile's initial").
     *
     * @return the name's first character in upper case, or "?" for a blank name
     */
    public String initial() {
        if (name == null || name.isBlank()) {
            return "?";
        }
        String trimmed = name.trim();
        // codePointAt/charCount: take one whole character, even an emoji made of two Java chars.
        int firstCharacterLength = Character.charCount(trimmed.codePointAt(0));
        return trimmed.substring(0, firstCharacterLength).toUpperCase(Locale.ROOT);
    }
}
