package com.gameflix.web;

import org.springframework.core.io.ClassPathResource;

/**
 * Decides which picture a game shows (run 32; docs/design/DESIGN.md "Covers"; D-118): the cover
 * file this app serves, or a generated cover when there is no file yet, so a page never shows a
 * broken image while art is still being made.
 *
 * <p>Where it sits: each game record the pages show (GameSummary, GameDetail, FavoriteGame,
 * PlayedGame) has a {@code coverUrl()} method that calls {@link #cover}, and the templates write
 * {@code th:src="${game.coverUrl()}"}. (Thymeleaf 3.1 does not let a template call a Spring bean
 * inside th:src, so the records ask this class instead; run 32, A-1.) The files are in
 * {@code src/main/resources/static/covers/}, put there by {@code scripts/import-covers.sh}; the
 * generated covers come from {@link CoverController}. It keeps no state, so its methods are static.
 *
 * <p>Rules: a cover an administrator entered as a full {@code https://} address is used as given.
 * Otherwise the game's slug names the file: {@code /covers/<slug>.jpg} when it exists, else
 * {@code /covers/generated/<slug>.svg}. Pages that do not know the slug (the game page, favorites,
 * history) pass null, and the slug is read from a cover address of the form
 * {@code /covers/<slug>.jpg}.
 */
public class CoverResolver {

    // A slug as the seed data writes them: lower-case letters, digits and dashes.
    private static final String SLUG_PATTERN = "[a-z0-9-]+";

    // The name used when no slug can be found at all.
    private static final String FALLBACK_KEY = "game";

    /**
     * The portrait cover's address.
     *
     * @param slug       the game's slug, or null when the page does not have it
     * @param coverImage the game's stored cover address (from Catalog)
     * @return the address for the page's {@code <img src>}
     */
    public static String cover(String slug, String coverImage) {
        if (isFullAddress(coverImage)) {
            return coverImage;
        }
        String key = key(slug, coverImage);
        if (exists("static/covers/" + key + ".jpg")) {
            return "/covers/" + key + ".jpg";
        }
        return "/covers/generated/" + key + ".svg";
    }

    /**
     * The wide art's address, which most games do not have.
     *
     * @param slug       the game's slug, or null
     * @param coverImage the game's stored cover address
     * @return {@code /covers/wide/<slug>.jpg}, or null when there is no wide art
     */
    public static String wide(String slug, String coverImage) {
        if (isFullAddress(coverImage)) {
            return null;
        }
        String key = key(slug, coverImage);
        if (exists("static/covers/wide/" + key + ".jpg")) {
            return "/covers/wide/" + key + ".jpg";
        }
        return null;
    }

    /**
     * @param coverImage a stored cover address, possibly null
     * @return true for an address on another site, entered by an administrator
     */
    private static boolean isFullAddress(String coverImage) {
        return coverImage != null && coverImage.startsWith("https://");
    }

    /**
     * Picks the name of the cover file: the slug, else the slug inside "/covers/<slug>.jpg", else
     * "game".
     *
     * <p>SECURITY: only a name of letters, digits and dashes is ever used, so no value from the
     * services can make the lookup leave the covers folder (for example with "../").
     */
    private static String key(String slug, String coverImage) {
        if (slug != null && slug.matches(SLUG_PATTERN)) {
            return slug;
        }
        if (coverImage != null && coverImage.startsWith("/covers/") && coverImage.endsWith(".jpg")) {
            String name = coverImage.substring("/covers/".length(), coverImage.length() - ".jpg".length());
            if (name.matches(SLUG_PATTERN)) {
                return name;
            }
        }
        return FALLBACK_KEY;
    }

    /**
     * @param path a path inside the application's classpath (src/main/resources)
     * @return true when the file is there
     */
    private static boolean exists(String path) {
        return new ClassPathResource(path).exists();
    }
}
