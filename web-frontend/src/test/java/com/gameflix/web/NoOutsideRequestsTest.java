package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The file checks of run 30-design-foundation (spec.md AC-2, the file part of AC-3, AC-4 and
 * AC-8; idea.md "Done when" 2 to 4; docs/design/DESIGN.md "Rules for every UX run" 3 and 7).
 *
 * <p>Every page is self-contained: no template and no rule in {@code gameflix.css} loads anything
 * from another host (no CDN, no remote fonts, no remote images). Every page template turns on
 * Bootstrap's dark theme on its {@code <html>} tag. {@code gameflix.css} holds the twelve design
 * values, the five self-hosted fonts and the eight avatar colours, and the font, licence and
 * Bootstrap files it needs are really there.
 *
 * <p>Where it sits: a plain JUnit test, no Spring. It reads the files under
 * {@code src/main/resources} (Maven runs tests from the {@code web-frontend} folder) as text.
 */
class NoOutsideRequestsTest {

    private static final Path RESOURCES = Path.of("src", "main", "resources");
    private static final Path TEMPLATES = RESOURCES.resolve("templates");
    private static final Path STATIC = RESOURCES.resolve("static");
    private static final Path GAMEFLIX_CSS = STATIC.resolve("css").resolve("gameflix.css");
    private static final Path BOOTSTRAP_CSS = STATIC.resolve("css").resolve("bootstrap.min.css");
    private static final Path BOOTSTRAP_LICENSE = STATIC.resolve("css").resolve("bootstrap.LICENSE");
    private static final Path FONTS = STATIC.resolve("fonts");

    // A src or href attribute, plain or th: (the \b also matches after "th:"), in either quote style.
    private static final Pattern SRC_OR_HREF =
            Pattern.compile("\\b(?:src|href)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);

    // A CSS url(...) reference, with or without quotes around the address.
    private static final Pattern CSS_URL =
            Pattern.compile("url\\(\\s*['\"]?([^'\")]*)", Pattern.CASE_INSENSITIVE);

    // The opening <html ...> tag of a page.
    private static final Pattern HTML_TAG = Pattern.compile("<html\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    // One @font-face rule with what is between its braces.
    private static final Pattern FONT_FACE = Pattern.compile("@font-face\\s*\\{([^}]*)\\}", Pattern.CASE_INSENSITIVE);

    // One CSS comment.
    private static final Pattern CSS_COMMENT = Pattern.compile("/\\*(.*?)\\*/", Pattern.DOTALL);

    // The twelve design values of DESIGN.md "Design values": name, then hex value.
    private static final String[][] DESIGN_VALUES = {
            {"--gf-bg", "#0B0D12"},
            {"--gf-surface", "#151922"},
            {"--gf-border", "#1E2430"},
            {"--gf-text", "#F2F4F8"},
            {"--gf-text-2", "#C9CFDA"},
            {"--gf-muted", "#9AA3B2"},
            {"--gf-accent", "#9D8CFF"},
            {"--gf-focus", "#B4A7FF"},
            {"--gf-brand", "#F4511E"},
            {"--gf-warn", "#FFB547"},
            {"--gf-ok", "#7FE0C4"},
            {"--gf-danger", "#FF8A80"}};

    // The five font files of the spec's contract, from @fontsource/* 5.x.
    private static final String[] FONT_FILES = {
            "chakra-petch-latin-600-normal.woff2",
            "chakra-petch-latin-700-normal.woff2",
            "inter-latin-400-normal.woff2",
            "inter-latin-500-normal.woff2",
            "inter-latin-600-normal.woff2"};

    // The components gameflix.css must have a comment heading for (DESIGN.md rule 7; spec.md AC-8).
    private static final String[] COMPONENT_HEADINGS = {
            "top bar", "button", "form", "table", "panel", "badge", "focus", "avatar"};

    /**
     * Rule AC-2 (DESIGN.md rule 3): no template loads anything from another host.
     * Sends: every .html file under templates/, read as text.
     * Expects: no src=, href=, th:src or th:href value (after Thymeleaf's @{ or | prefix) and no
     * url( reference starts with http://, https:// or //. The xmlns:th declaration is not a
     * reference, so it is not matched.
     */
    @Test
    void templates_referenceNothingOnAnotherHost() throws IOException {
        List<Path> templates = templateFiles();
        assertFalse(templates.isEmpty(), "no templates found under " + TEMPLATES.toAbsolutePath());

        List<String> offenders = new ArrayList<>();
        for (Path template : templates) {
            String text = Files.readString(template, StandardCharsets.UTF_8);
            Matcher attribute = SRC_OR_HREF.matcher(text);
            while (attribute.find()) {
                String value = attribute.group(2);
                if (value == null) {
                    value = attribute.group(3);
                }
                if (isOutside(value)) {
                    offenders.add(template + ": " + attribute.group());
                }
            }
            Matcher url = CSS_URL.matcher(text);
            while (url.find()) {
                if (isOutside(url.group(1))) {
                    offenders.add(template + ": " + url.group());
                }
            }
        }
        assertTrue(offenders.isEmpty(), "outside references in templates: " + offenders);
    }

    /**
     * Rule AC-2: the CDN host is gone from every template, not only from attributes.
     * Sends: every .html file under templates/, read as text.
     * Expects: none contains "cdn.jsdelivr.net".
     */
    @Test
    void templates_doNotMentionTheCdnHost() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path template : templateFiles()) {
            String text = Files.readString(template, StandardCharsets.UTF_8);
            if (text.contains("cdn.jsdelivr.net")) {
                offenders.add(template.toString());
            }
        }
        assertTrue(offenders.isEmpty(), "templates still naming cdn.jsdelivr.net: " + offenders);
    }

    /**
     * Rule AC-2 (DESIGN.md rule 3): the GameFlix stylesheet exists and loads no remote font or image.
     * Sends: static/css/gameflix.css, read as text.
     * Expects: the file exists; no url( reference starts with http://, https:// or //.
     */
    @Test
    void gameflixCss_referencesNothingOnAnotherHost() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);

        List<String> offenders = new ArrayList<>();
        Matcher url = CSS_URL.matcher(css);
        while (url.find()) {
            if (isOutside(url.group(1))) {
                offenders.add(url.group());
            }
        }
        assertTrue(offenders.isEmpty(), "outside url( references in gameflix.css: " + offenders);
    }

    /**
     * Rule AC-3 (file part; idea.md Behavior): every page is in Bootstrap's dark theme.
     * Sends: every .html file under templates/ except fragments.html and admin/fields.html (they
     * are fragments, not pages).
     * Expects: each one's opening html tag has data-bs-theme="dark".
     */
    @Test
    void everyPageTemplate_hasDarkThemeOnHtmlTag() throws IOException {
        List<String> missing = new ArrayList<>();
        int pages = 0;
        for (Path template : templateFiles()) {
            String relative = TEMPLATES.relativize(template).toString().replace('\\', '/');
            if (relative.equals("fragments.html") || relative.equals("admin/fields.html")) {
                continue;
            }
            pages = pages + 1;
            String text = Files.readString(template, StandardCharsets.UTF_8);
            Matcher html = HTML_TAG.matcher(text);
            if (!html.find() || !html.group().contains("data-bs-theme=\"dark\"")) {
                missing.add(relative);
            }
        }
        assertTrue(pages > 0, "no page templates found");
        assertTrue(missing.isEmpty(), "pages whose <html> lacks data-bs-theme=\"dark\": " + missing);
    }

    /**
     * Rule AC-4 (DESIGN.md "Design values"): gameflix.css defines the twelve named values with
     * DESIGN.md's hex values.
     * Sends: static/css/gameflix.css, read as text.
     * Expects: for each name, a declaration "name: #hex" (case-insensitive).
     */
    @Test
    void gameflixCss_definesTheTwelveDesignValues() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);

        List<String> missing = new ArrayList<>();
        for (String[] value : DESIGN_VALUES) {
            // The name must not run on (so --gf-text does not match --gf-text-2), then the value.
            Pattern declaration = Pattern.compile(Pattern.quote(value[0]) + "\\s*:\\s*" + Pattern.quote(value[1])
                    + "(?![0-9a-fA-F])", Pattern.CASE_INSENSITIVE);
            if (!declaration.matcher(css).find()) {
                missing.add(value[0] + ": " + value[1]);
            }
        }
        assertTrue(missing.isEmpty(), "design values missing from gameflix.css: " + missing);
    }

    /**
     * Rule AC-4 (idea.md Behavior): the two families are self-hosted in five weights, and text
     * shows at once in a fallback font while they load.
     * Sends: static/css/gameflix.css, read as text.
     * Expects: exactly five @font-face rules; each has font-display: swap and a url( to /fonts/.
     */
    @Test
    void gameflixCss_hasFiveFontFacesWithSwap() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);

        int count = 0;
        Matcher fontFace = FONT_FACE.matcher(css);
        while (fontFace.find()) {
            count = count + 1;
            String body = fontFace.group(1);
            assertTrue(Pattern.compile("font-display\\s*:\\s*swap", Pattern.CASE_INSENSITIVE).matcher(body).find(),
                    "@font-face without font-display: swap: " + body);
            assertTrue(body.contains("/fonts/"), "@font-face not loading from /fonts/: " + body);
        }
        assertEquals(5, count, "expected five @font-face rules in gameflix.css");
    }

    /**
     * Rule AC-4 (spec.md contract "Theme"): the avatar colours moved out of the inline style into
     * gameflix.css, all eight of them.
     * Sends: static/css/gameflix.css, read as text.
     * Expects: selectors .avatar-1 to .avatar-8; no inline style block left in fragments.html.
     */
    @Test
    void gameflixCss_definesTheEightAvatars() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);

        for (int number = 1; number <= 8; number++) {
            Pattern selector = Pattern.compile("\\.avatar-" + number + "(?![0-9a-zA-Z-])");
            assertTrue(selector.matcher(css).find(), ".avatar-" + number + " missing from gameflix.css");
        }
        String fragments = Files.readString(TEMPLATES.resolve("fragments.html"), StandardCharsets.UTF_8);
        assertFalse(fragments.contains("<style"), "the inline <style> in fragments.html should be gone");
    }

    /**
     * Rule AC-4 (spec.md contract "Fonts"): the five woff2 files and both OFL licences are there.
     * Sends: the files under static/fonts/.
     * Expects: each exists and is not empty.
     */
    @Test
    void fontAndLicenceFiles_existAndAreNotEmpty() throws IOException {
        List<String> files = new ArrayList<>(List.of(FONT_FILES));
        files.add("OFL-ChakraPetch.txt");
        files.add("OFL-Inter.txt");

        List<String> missing = new ArrayList<>();
        for (String name : files) {
            Path file = FONTS.resolve(name);
            if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                missing.add(name);
            }
        }
        assertTrue(missing.isEmpty(), "missing or empty in static/fonts/: " + missing);
    }

    /**
     * Rule (review finding 13): every font the stylesheet asks for is a file in static/fonts/, so no
     * @font-face rule points at a file that is not there.
     * Sends: static/css/gameflix.css.
     * Expects: each url("../fonts/NAME") names an existing, non-empty file.
     */
    @Test
    void gameflixCss_fontUrlsNameExistingFiles() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);
        Matcher matcher = Pattern.compile("url\\(\"\\.\\./fonts/([^\"]+)\"\\)").matcher(css);
        int found = 0;
        List<String> missing = new ArrayList<>();
        while (matcher.find()) {
            found++;
            Path file = FONTS.resolve(matcher.group(1));
            if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                missing.add(matcher.group(1));
            }
        }
        assertTrue(found == 5, "expected five font urls, found " + found);
        assertTrue(missing.isEmpty(), "font files named in gameflix.css but missing: " + missing);
    }

    /**
     * Rule AC-4 (spec.md contract "Bootstrap"): Bootstrap 5.3.3 is served from this site, with its
     * licence beside it.
     * Sends: static/css/bootstrap.min.css and static/css/bootstrap.LICENSE.
     * Expects: the CSS starts (first 300 characters) with the "Bootstrap v5.3.3" banner; the
     * licence exists and is not empty.
     */
    @Test
    void bootstrap_isSelfHostedVersion533WithLicence() throws IOException {
        String bootstrap = readRequired(BOOTSTRAP_CSS);
        String start = bootstrap.substring(0, Math.min(300, bootstrap.length()));

        assertTrue(Pattern.compile("Bootstrap\\s+v5\\.3\\.3\\b").matcher(start).find(),
                "bootstrap.min.css does not start with the v5.3.3 banner: " + start);
        assertTrue(Files.isRegularFile(BOOTSTRAP_LICENSE) && Files.size(BOOTSTRAP_LICENSE) > 0,
                "static/css/bootstrap.LICENSE missing or empty");
    }

    /**
     * Rule AC-8 (idea.md Constraints): fragments.html explains, as a security note, why the files
     * are self-hosted.
     * Sends: templates/fragments.html, read as text.
     * Expects: a "SECURITY:" comment that mentions the CDN and the trust chain (the old note about
     * integrity= does not say "trust", so it does not count).
     */
    @Test
    void fragments_hasSecurityNoteAboutSelfHosting() throws IOException {
        String fragments = Files.readString(TEMPLATES.resolve("fragments.html"), StandardCharsets.UTF_8);

        boolean found = false;
        int at = fragments.indexOf("SECURITY:");
        while (at >= 0 && !found) {
            // The note runs to the end of its HTML comment.
            int end = fragments.indexOf("-->", at);
            if (end < 0) {
                end = fragments.length();
            }
            String note = fragments.substring(at, end).toLowerCase(Locale.ROOT);
            if (note.contains("cdn") && note.contains("trust")) {
                found = true;
            }
            at = fragments.indexOf("SECURITY:", at + 1);
        }
        assertTrue(found, "no SECURITY: comment about self-hosting removing the CDN from the trust chain");
    }

    /**
     * Rule AC-8 (DESIGN.md rule 7): gameflix.css is explainable, with a commented section per
     * component.
     * Sends: static/css/gameflix.css, read as text.
     * Expects: CSS comments naming the top bar, buttons, forms, tables, panels, badges, the focus
     * outline and avatars (case-insensitive).
     */
    @Test
    void gameflixCss_hasACommentHeadingPerComponent() throws IOException {
        String css = readRequired(GAMEFLIX_CSS);

        StringBuilder comments = new StringBuilder();
        Matcher comment = CSS_COMMENT.matcher(css);
        while (comment.find()) {
            comments.append(comment.group(1).toLowerCase(Locale.ROOT)).append('\n');
        }
        List<String> missing = new ArrayList<>();
        for (String heading : COMPONENT_HEADINGS) {
            if (comments.indexOf(heading) < 0) {
                missing.add(heading);
            }
        }
        assertTrue(missing.isEmpty(), "gameflix.css has no comment heading for: " + missing);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * @param value an attribute or url( value as written in the file
     * @return true when, after Thymeleaf's {@code @{}, {@code |} or quote prefix, it points at
     *         another host (http://, https:// or a protocol-relative //)
     */
    private static boolean isOutside(String value) {
        String address = value.trim();
        if (address.startsWith("@{")) {
            address = address.substring(2).trim();
        }
        while (address.startsWith("|") || address.startsWith("'")) {
            address = address.substring(1).trim();
        }
        String lower = address.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("//");
    }

    /**
     * Reads a file that this run must have created; a missing file fails the test (never passes it).
     *
     * @param file the file
     * @return its text
     */
    private static String readRequired(Path file) throws IOException {
        assertTrue(Files.isRegularFile(file), file + " does not exist");
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** @return every .html file under templates/, in sub-folders too */
    private static List<Path> templateFiles() throws IOException {
        List<Path> found = new ArrayList<>();
        collectHtml(TEMPLATES, found);
        return found;
    }

    /**
     * Adds the .html files in a folder and its sub-folders to the list.
     *
     * @param folder the folder to look in
     * @param found  the list to add to
     */
    private static void collectHtml(Path folder, List<Path> found) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry)) {
                    collectHtml(entry, found);
                } else if (entry.getFileName().toString().endsWith(".html")) {
                    found.add(entry);
                }
            }
        }
    }
}
