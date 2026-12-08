package com.gameflix.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Unit tests for {@link CoverResolver}, the one class that decides which image a game's
 * {@code <img>} shows (run 32-cover-art, spec.md contract "CoverResolver" and AC-2; idea.md
 * "Done when" 2; docs/design/DESIGN.md "Covers").
 *
 * <p>Where it sits: templates call {@code ${@coverResolver.cover(slug, coverImage)}}; the resolver
 * looks for {@code static/covers/<key>.jpg} on the classpath. The test classpath holds one such
 * file, {@code src/test/resources/static/covers/fixture-cover.jpg} (an 8 by 6 pixel JPEG), and no
 * wide art. No Spring context, server or network: the resolver is created with {@code new}.
 */
class CoverResolverTest {

    // A slug that has a cover file on the test classpath.
    private static final String WITH_FILE = "fixture-cover";

    // A slug that has no cover file anywhere.
    private static final String WITHOUT_FILE = "no-such-cover-game";


    /**
     * Rule AC-2 (contract: file present → the file path).
     * Sends: cover("fixture-cover", null); static/covers/fixture-cover.jpg exists.
     * Expects: "/covers/fixture-cover.jpg".
     */
    @Test
    void cover_filePresent_returnsFilePath() {
        assertEquals("/covers/fixture-cover.jpg", CoverResolver.cover(WITH_FILE, null));
    }

    /**
     * Rule AC-2 (contract: absent → the generated path).
     * Sends: cover("no-such-cover-game", null); no such file.
     * Expects: "/covers/generated/no-such-cover-game.svg".
     */
    @Test
    void cover_fileAbsent_returnsGeneratedPath() {
        assertEquals("/covers/generated/no-such-cover-game.svg", CoverResolver.cover(WITHOUT_FILE, null));
    }

    /**
     * Rule AC-2 (contract: absent → the generated path, even when the stored coverImage is an old
     * local path; only https:// is passed through).
     * Sends: cover("no-such-cover-game", "/covers/no-such-cover-game.jpg").
     * Expects: "/covers/generated/no-such-cover-game.svg".
     */
    @Test
    void cover_fileAbsentWithLocalCoverImage_returnsGeneratedPath() {
        assertEquals("/covers/generated/no-such-cover-game.svg",
                CoverResolver.cover(WITHOUT_FILE, "/covers/no-such-cover-game.jpg"));
    }

    /**
     * Rule AC-2 (contract: with no usable slug, the key is the slug inside a coverImage of the form
     * /covers/&lt;slug&gt;.jpg).
     * Sends: cover(null, "/covers/fixture-cover.jpg").
     * Expects: "/covers/fixture-cover.jpg".
     */
    @Test
    void cover_nullSlug_usesSlugFromCoverImage() {
        assertEquals("/covers/fixture-cover.jpg", CoverResolver.cover(null, "/covers/fixture-cover.jpg"));
    }

    /**
     * Rule AC-2 (contract: wide → null when static/covers/wide/&lt;key&gt;.jpg does not exist).
     * Sends: wide("fixture-cover", null) and wide("no-such-cover-game", null); no wide files exist.
     * Expects: null both times.
     */
    @Test
    void wide_absent_returnsNull() {
        assertNull(CoverResolver.wide(WITH_FILE, null));
        assertNull(CoverResolver.wide(WITHOUT_FILE, null));
    }

    /**
     * Rule AC-2 (contract: an administrator-entered https:// coverImage is returned as given by
     * cover, and wide returns null for it).
     * Sends: cover("fixture-cover", "https://example.test/a.png"), the same for wide.
     * Expects: "https://example.test/a.png" from cover; null from wide.
     */
    @Test
    void httpsCoverImage_isPassedThrough() {
        String external = "https://example.test/a.png";

        assertEquals(external, CoverResolver.cover(WITH_FILE, external));
        assertNull(CoverResolver.wide(WITH_FILE, external));
    }

    /**
     * Rule AC-2 (contract: https:// is passed through whatever the slug is).
     * Sends: cover(null, "https://example.test/a.png").
     * Expects: "https://example.test/a.png".
     */
    @Test
    void httpsCoverImage_nullSlug_isPassedThrough() {
        assertEquals("https://example.test/a.png", CoverResolver.cover(null, "https://example.test/a.png"));
    }

    /**
     * Rule AC-2 (contract: a slug that does not match [a-z0-9-]+ is never used as a path; the key
     * becomes the slug in coverImage).
     * Sends: cover("../x", "/covers/fixture-cover.jpg").
     * Expects: "/covers/fixture-cover.jpg".
     */
    @Test
    void cover_pathSlug_fallsBackToCoverImageKey() {
        assertEquals("/covers/fixture-cover.jpg", CoverResolver.cover("../x", "/covers/fixture-cover.jpg"));
    }

    /**
     * Rule AC-2 (contract: a bad slug and no usable coverImage → the key is "game").
     * Sends: cover("../x", null) and cover("A B", null).
     * Expects: "/covers/generated/game.svg" both times.
     */
    @Test
    void cover_badSlugNoCoverImage_usesGame() {
        assertEquals("/covers/generated/game.svg", CoverResolver.cover("../x", null));
        assertEquals("/covers/generated/game.svg", CoverResolver.cover("A B", null));
    }

    /**
     * Rule AC-2 (contract: a coverImage that is not of the form /covers/&lt;slug&gt;.jpg gives no key,
     * so a path trick in it is not used either).
     * Sends: cover("A B", "/covers/../secret.jpg") and cover(null, "/img/x.png").
     * Expects: "/covers/generated/game.svg" both times.
     */
    @Test
    void cover_badSlugAndOddCoverImage_usesGame() {
        assertEquals("/covers/generated/game.svg", CoverResolver.cover("A B", "/covers/../secret.jpg"));
        assertEquals("/covers/generated/game.svg", CoverResolver.cover(null, "/img/x.png"));
    }

    /**
     * Rule AC-2 (contract: wide uses the same key rules, so a bad slug is not used as a path).
     * Sends: wide("../x", null).
     * Expects: null (there is no static/covers/wide/game.jpg).
     */
    @Test
    void wide_badSlug_returnsNull() {
        assertNull(CoverResolver.wide("../x", null));
    }
}
