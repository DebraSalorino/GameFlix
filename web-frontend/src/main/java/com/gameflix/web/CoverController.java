package com.gameflix.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;


/**
 * Draws a cover for a game that has no cover file yet (run 32; docs/design/DESIGN.md "Covers";
 * D-118): flat shapes in one of eight dark palettes and one of four layouts, picked from the
 * game's slug, so each game always gets the same picture and the catalog never shows a broken
 * image.
 *
 * <p>Where it sits: {@link CoverResolver} points an {@code <img>} here when
 * {@code static/covers/<slug>.jpg} does not exist. No sign-in is needed: it is a picture.
 *
 * <p>The picture has no text (the page shows the title next to it) and is built only from the
 * fixed strings below: the slug picks among them but is never written into the SVG.
 */
// @Controller: a Spring MVC controller; this method returns the response body itself.
@Controller
public class CoverController {

    // A slug as the seed data writes them, at most 80 characters.
    private static final String SLUG_PATTERN = "[a-z0-9-]{1,80}";

    // Eight dark palettes: background, then three shape colours (light enough to stand out).
    private static final String[][] PALETTES = {
        {"#2A1320", "#FF7A3D", "#C4452D", "#7A2A2A"},
        {"#0F1E2E", "#4FC3F7", "#1E6FA8", "#123A5C"},
        {"#14261C", "#9CCC65", "#3E7D4A", "#1F4A2C"},
        {"#22163A", "#B39DDB", "#6A4FB3", "#3B2A6B"},
        {"#2B2312", "#FFD54F", "#C49A2C", "#6B5420"},
        {"#102A2A", "#4DD0C4", "#1F8A80", "#145450"},
        {"#2E1426", "#F48FB1", "#B0457A", "#6A2448"},
        {"#1A1D24", "#CFD8DC", "#78909C", "#3A4550"},
    };

    // Four layouts of shapes on a 600 x 800 canvas; %1$s to %3$s are the three shape colours.
    private static final String[] LAYOUTS = {
        // A sun over two ranges of hills.
        "<circle cx=\"390\" cy=\"300\" r=\"150\" fill=\"%1$s\"/>"
            + "<polygon points=\"0,560 170,430 330,540 470,450 600,540 600,800 0,800\" fill=\"%2$s\"/>"
            + "<polygon points=\"0,650 150,560 320,660 480,590 600,660 600,800 0,800\" fill=\"%3$s\"/>",
        // A planet low on the right with a ring, under a diagonal band.
        "<polygon points=\"0,120 600,0 600,180 0,300\" fill=\"%3$s\"/>"
            + "<circle cx=\"420\" cy=\"560\" r=\"210\" fill=\"%2$s\"/>"
            + "<ellipse cx=\"420\" cy=\"560\" rx=\"300\" ry=\"46\" fill=\"none\" stroke=\"%1$s\" stroke-width=\"14\"/>",
        // Shards rising from the bottom edge.
        "<polygon points=\"60,800 200,260 300,800\" fill=\"%2$s\"/>"
            + "<polygon points=\"240,800 400,140 520,800\" fill=\"%1$s\"/>"
            + "<polygon points=\"420,800 560,380 600,420 600,800\" fill=\"%3$s\"/>",
        // Three rings around one point, and a horizon.
        "<circle cx=\"300\" cy=\"340\" r=\"230\" fill=\"%3$s\"/>"
            + "<circle cx=\"300\" cy=\"340\" r=\"150\" fill=\"%2$s\"/>"
            + "<circle cx=\"300\" cy=\"340\" r=\"70\" fill=\"%1$s\"/>"
            + "<rect y=\"620\" width=\"600\" height=\"180\" fill=\"%3$s\"/>",
    };

    /**
     * The generated cover for one slug.
     *
     * @param slug the game's slug, from the address
     * @return 200 with the SVG (cached by the browser for a day), or 404 for a malformed slug
     */
    // @GetMapping: handles GET /covers/generated/ember-wastes-run.svg; {slug} is the part before ".svg".
    @GetMapping("/covers/generated/{slug}.svg")
    public ResponseEntity<String> generated(@PathVariable String slug) {
        if (!slug.matches(SLUG_PATTERN)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("image/svg+xml"))
                // The browser and any cache may keep the picture for a day (86400 seconds): it never
                // changes for a given slug.
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=86400")
                .body(svg(slug));
    }

    /**
     * Builds the picture. String.hashCode is the same on every machine and every run, so a slug
     * always picks the same palette and layout; Math.floorMod keeps the index positive.
     *
     * @param slug a valid slug
     * @return the SVG document
     */
    static String svg(String slug) {
        int hash = slug.hashCode();
        String[] palette = PALETTES[Math.floorMod(hash, PALETTES.length)];
        // Divide first, so the layout does not simply follow the palette.
        String layout = LAYOUTS[Math.floorMod(hash / PALETTES.length, LAYOUTS.length)];
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"600\" height=\"800\" viewBox=\"0 0 600 800\">"
                + "<rect width=\"600\" height=\"800\" fill=\"" + palette[0] + "\"/>"
                + layout.formatted(palette[1], palette[2], palette[3])
                + "</svg>";
    }
}
