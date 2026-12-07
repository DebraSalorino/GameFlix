package com.gameflix.web;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the one JavaScript file of the project, {@code static/js/heartbeat.js}, as text (run
 * 18-sessions-and-heartbeat, spec.md contract; AC-4; idea.md "Done when" 7; docs/SPEC-R2.md
 * section 8.5). No browser runs it here: the file is read from disk and its required parts are
 * looked for.
 *
 * <p>Maven runs tests from the module folder, so the path is relative to {@code web-frontend/}.
 */
class HeartbeatScriptTest {

    private static final Path SCRIPT = Path.of("src/main/resources/static/js/heartbeat.js");

    /**
     * Run 18, AC-4. Rule (SPEC-R2 8.5; idea.md Constraints): the script exists and is under 40 lines.
     * Sends: reads heartbeat.js.
     * Expects: the file exists and has fewer than 40 lines.
     */
    @Test
    void script_existsAndIsUnder40Lines() throws IOException {
        assertTrue(Files.exists(SCRIPT), SCRIPT + " is missing");
        List<String> lines = Files.readAllLines(SCRIPT);
        assertTrue(lines.size() < 40, "heartbeat.js has " + lines.size() + " lines; it must be under 40");
    }

    /**
     * Run 18, AC-4. Rule (contract heartbeat.js): it posts to /play/sessions/{id}/heartbeat on a
     * timer, handles 403 and 409 (showing "This session has ended."), and can stop.
     * Sends: reads heartbeat.js.
     * Expects: it contains "/play/sessions/", "403", "409", "This session has ended.",
     * setInterval or setTimeout, and clearInterval, clearTimeout or a "stop".
     */
    @Test
    void script_postsOnATimer_andHandles403And409() throws IOException {
        String text = Files.readString(SCRIPT);

        assertTrue(text.contains("/play/sessions/"), "must post to /play/sessions/{id}/heartbeat");
        assertTrue(text.contains("403"), "must handle 403");
        assertTrue(text.contains("409"), "must handle 409");
        assertTrue(text.contains("This session has ended."), "must show \"This session has ended.\"");
        assertTrue(text.contains("setInterval") || text.contains("setTimeout"), "must run on a timer");
        assertTrue(text.contains("clearInterval") || text.contains("clearTimeout") || text.contains("stop"),
                "must be able to stop");
    }

    /**
     * Run 18. Rule (docs/conventions.md: commented for a learner; SPEC-R2 8.5).
     * Sends: reads heartbeat.js.
     * Expects: it has "//" comments.
     */
    @Test
    void script_hasComments() throws IOException {
        assertTrue(Files.readString(SCRIPT).contains("//"), "heartbeat.js must be commented");
    }
}
