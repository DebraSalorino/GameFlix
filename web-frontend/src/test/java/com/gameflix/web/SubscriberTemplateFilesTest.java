package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The templates run 36-account-and-plans restyles carry no inline styles, and the fragments file
 * defines the new greyed cover card (spec.md AC-8 and contract "Rule", "Favorites /favorites";
 * docs/design/DESIGN.md "Rules for every UX run").
 *
 * <p>Where it sits: a plain JUnit test with no Spring at all, like {@link CatalogTemplateFilesTest}.
 * It reads the templates from the module's template folder as text. No server, network or service.
 */
class SubscriberTemplateFilesTest {

    // Maven runs tests from web-frontend/, so this is the module's template folder.
    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    // A style attribute: " style=" after a space or line break inside a tag (th:style is not one).
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("\\sstyle=\"");

    // The twelve templates of spec.md AC-8.
    private static final List<String> TEMPLATE_NAMES = List.of(
            "plans.html", "checkout.html", "upgrade.html", "pay.html", "payment.html", "cancel-confirm.html",
            "account.html", "profiles.html", "account-profiles.html", "favorites.html", "history.html", "play.html");

    /**
     * Run 36, AC-8. Rule (spec.md contract "Rule"): no style attribute remains in the templates
     * this run touches.
     * Sends: nothing; reads the twelve templates listed in AC-8.
     * Expects: none of them contains a " style=\"" attribute; the message names every one that does.
     */
    @Test
    void subscriberTemplates_haveNoInlineStyle() throws IOException {
        List<String> withStyle = new ArrayList<>();
        for (String name : TEMPLATE_NAMES) {
            String template = Files.readString(TEMPLATES.resolve(name));
            if (STYLE_ATTRIBUTE.matcher(template).find()) {
                withStyle.add(name);
            }
        }

        assertTrue(withStyle.isEmpty(), "templates with a style attribute: " + withStyle);
    }

    /**
     * Run 36, AC-5 (spec.md "Favorites /favorites": the new fragment). Rule: fragments.html defines
     * the greyed card for games that have left the catalog with the parameters the spec names.
     * Sends: nothing; reads templates/fragments.html.
     * Expects: th:fragment="cover-card-gone(title, coverUrl, note)".
     */
    @Test
    void fragmentsHtml_definesCoverCardGone() throws IOException {
        String fragments = Files.readString(TEMPLATES.resolve("fragments.html"));

        assertTrue(fragments.contains("th:fragment=\"cover-card-gone(title, coverUrl, note)\""),
                "fragments.html must define th:fragment=\"cover-card-gone(title, coverUrl, note)\"");
    }
}
