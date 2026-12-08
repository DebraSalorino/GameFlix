package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The consistency pass over every template (run 37-admin-and-polish, spec.md AC-2 and AC-3 and
 * the contract row "Consistency"; idea.md "Behavior" (consistency pass) and "Done when" 2 and 3;
 * docs/design/DESIGN.md "Rules for every UX run").
 *
 * <p>Where it sits: a plain JUnit test with no Spring at all, like {@link SubscriberTemplateFilesTest}.
 * It reads every {@code .html} file under the module's template folder (sub-folders included) as
 * text. No server, network or service.
 */
class TemplateConsistencyTest {

    // Maven runs tests from web-frontend/, so this is the module's template folder.
    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    // A style attribute: " style=" after a space or line break inside a tag (th:style is not one).
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("\\sstyle=\"");

    // A hex colour: "#" and exactly 3 or 6 hex digits, then no more letters, digits or "_".
    // Not after "&" (an entity such as &#123;) and not after a letter, digit or "_".
    private static final Pattern HEX_COLOUR =
            Pattern.compile("(?<![&\\w])#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{3})(?!\\w)");

    // An href or th:href value: a link to "#main" or "#add" is a place on the page, not a colour.
    private static final Pattern HREF_VALUE = Pattern.compile("href=\"[^\"]*\"");

    // The two templates that are only pieces of other pages (spec.md contract "Consistency").
    private static final List<String> NOT_PAGES = List.of("fragments.html", "admin/fields.html");

    // The three shared fragments every page template includes.
    private static final List<String> SHARED_FRAGMENTS = List.of(
            "fragments :: head(", "fragments :: header", "fragments :: footer");

    /**
     * Rule AC-2 (spec.md "Consistency": no style attribute in any template; idea.md "Done when" 2).
     * Sends: nothing; reads every template under templates/, sub-folders included.
     * Expects: none contains a " style=\"" attribute; the message names every one that does.
     */
    @Test
    void everyTemplate_hasNoInlineStyle() throws IOException {
        List<String> withStyle = new ArrayList<>();
        for (Path file : allTemplates()) {
            String template = Files.readString(file);
            if (STYLE_ATTRIBUTE.matcher(template).find()) {
                withStyle.add(name(file));
            }
        }

        assertTrue(withStyle.isEmpty(), "templates with a style attribute: " + withStyle);
    }

    /**
     * Rule AC-2 (spec.md "Consistency": no hex colour in any template; idea.md "no template uses a
     * colour outside the design values"; the colours live in gameflix.css).
     * Sends: nothing; reads every template, with href and th:href values taken out first.
     * Expects: no "#rgb" or "#rrggbb"; the message names each file and what was found.
     */
    @Test
    void everyTemplate_hasNoHexColour() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path file : allTemplates()) {
            // Links to places on the page ("#main") are not colours, so their values are removed.
            String template = HREF_VALUE.matcher(Files.readString(file)).replaceAll("href=\"\"");
            Matcher colour = HEX_COLOUR.matcher(template);
            while (colour.find()) {
                found.add(name(file) + " " + colour.group());
            }
        }

        assertTrue(found.isEmpty(), "hex colours in templates: " + found);
    }

    /**
     * Rule (this test's own pattern): the hex pattern finds real colours and ignores entities,
     * Thymeleaf helpers and links, so AC-2 fails only for a real colour.
     * Sends: sample text, no files.
     * Expects: "#fff" and "#0B0D12" found; "&amp;#123;", "${#dates.format(x)}", "#temporals",
     * "#1234" and "a#abc" not found; href="#add" not found once href values are removed.
     */
    @Test
    void hexPattern_findsColoursOnly() {
        assertTrue(HEX_COLOUR.matcher("color: #fff;").find(), "#fff is a colour");
        assertTrue(HEX_COLOUR.matcher("fill=\"#0B0D12\"").find(), "#0B0D12 is a colour");
        assertFalse(HEX_COLOUR.matcher("&#123;").find(), "an entity is not a colour");
        assertFalse(HEX_COLOUR.matcher("${#dates.format(x)}").find(), "a Thymeleaf helper is not a colour");
        assertFalse(HEX_COLOUR.matcher("${#temporals.format(x)}").find(), "#temporals is not a colour");
        assertFalse(HEX_COLOUR.matcher("#1234 ").find(), "four digits is not a colour");
        assertFalse(HEX_COLOUR.matcher("a#abc").find(), "a # inside a word is not a colour");
        String link = HREF_VALUE.matcher("<a href=\"#add\">Add</a>").replaceAll("href=\"\"");
        assertFalse(HEX_COLOUR.matcher(link).find(), "a link to #add is not a colour");
    }

    /**
     * Rule AC-3 (spec.md "Consistency"; idea.md "Done when" 3): every page template includes the
     * shared head, top bar and footer.
     * Sends: nothing; reads every template except fragments.html and admin/fields.html.
     * Expects: each contains "fragments :: head(" (the bracket tells it apart from "header"), "fragments :: header" and "fragments :: footer";
     * the message names each file and the missing fragment. At least 30 page templates are read,
     * so a wrong folder cannot pass by reading nothing.
     */
    @Test
    void everyPageTemplate_includesHeadHeaderAndFooter() throws IOException {
        List<String> missing = new ArrayList<>();
        int pages = 0;
        for (Path file : allTemplates()) {
            String name = name(file);
            // Fragment files are pieces of pages, not pages.
            if (NOT_PAGES.contains(name)) {
                continue;
            }
            pages++;
            String template = Files.readString(file);
            for (String fragment : SHARED_FRAGMENTS) {
                if (!template.contains(fragment)) {
                    missing.add(name + " lacks " + fragment);
                }
            }
        }

        assertTrue(pages >= 30, "expected at least 30 page templates, read " + pages);
        assertTrue(missing.isEmpty(), "page templates without a shared fragment: " + missing);
    }

    // ------------------------------------------------------------------ helpers

    /** @return every .html file under the template folder, sub-folders included, in name order */
    private static List<Path> allTemplates() throws IOException {
        List<Path> files = new ArrayList<>();
        // Files.walk must be closed, so it sits in a try-with-resources block.
        try (Stream<Path> walk = Files.walk(TEMPLATES)) {
            List<Path> everything = walk.toList();
            for (Path file : everything) {
                if (file.toString().endsWith(".html")) {
                    files.add(file);
                }
            }
        }
        // Name order, so the failure messages list the files the same way every time.
        files.sort(null);
        assertFalse(files.isEmpty(), "no templates found under " + TEMPLATES.toAbsolutePath());
        return files;
    }

    /** @return the file's path inside the template folder with "/" separators, e.g. "admin/game.html" */
    private static String name(Path file) {
        return TEMPLATES.relativize(file).toString().replace('\\', '/');
    }
}
