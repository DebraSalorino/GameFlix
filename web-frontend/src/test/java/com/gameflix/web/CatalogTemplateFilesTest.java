package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The catalog templates carry no inline styles and no JavaScript (run 33-catalog-page, spec.md
 * AC-8 and contract "CSS": "No inline styles, no JavaScript"; docs/design/DESIGN.md "Rules for
 * every UX run").
 *
 * <p>Where it sits: a plain JUnit test with no Spring at all. It reads {@code index.html} and
 * {@code fragments.html} (which holds the {@code cover-card} fragment) from the module's template
 * folder as text. No server, network or service.
 */
class CatalogTemplateFilesTest {

    // Maven runs tests from web-frontend/, so this is the module's template folder.
    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    // A style attribute: " style=" after a space or line break inside a tag (th:style is not one).
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("\\sstyle=\"");

    /**
     * Rule AC-8: the catalog page's template has no style attribute and no script element.
     * Sends: nothing; reads templates/index.html.
     * Expects: no " style=\"" and no "&lt;script".
     */
    @Test
    void indexHtml_hasNoInlineStyleAndNoScript() throws IOException {
        String index = Files.readString(TEMPLATES.resolve("index.html"));

        assertFalse(STYLE_ATTRIBUTE.matcher(index).find(), "index.html has a style attribute");
        assertFalse(index.contains("<script"), "index.html has a <script element");
    }

    /**
     * Rule AC-8 (contract "Cover card": the fragment lives in fragments.html): the fragments file
     * defines cover-card and has no style attribute and no script element.
     * Sends: nothing; reads templates/fragments.html.
     * Expects: th:fragment="cover-card(game, planName, note, warn, fav)"; no " style=\"" and no
     * "&lt;script".
     */
    @Test
    void fragmentsHtml_hasCoverCard_noInlineStyleAndNoScript() throws IOException {
        String fragments = Files.readString(TEMPLATES.resolve("fragments.html"));

        assertTrue(fragments.contains("th:fragment=\"cover-card(game, planName, note, warn, fav)\""),
                "fragments.html must define th:fragment=\"cover-card(game, planName, note, warn, fav)\"");
        assertFalse(STYLE_ATTRIBUTE.matcher(fragments).find(), "fragments.html has a style attribute");
        assertFalse(fragments.contains("<script"), "fragments.html has a <script element");
    }
}
