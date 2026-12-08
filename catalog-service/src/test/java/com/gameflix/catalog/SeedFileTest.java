package com.gameflix.catalog;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the real catalog data file {@code seed/games.json} (run 31-catalog-data, spec.md AC-2;
 * idea.md "Done when" 2).
 *
 * <p>Where it sits: a plain unit test with no Spring and no database. It reads the file from the
 * class path exactly as {@link DataSeeder} does at start-up, but as a Jackson tree, so it checks
 * the data itself and not the seeder's code. A missing file fails the test (it is never skipped).
 */
class SeedFileTest {

    // Where the seeder reads the data from (spec.md "Contract", Data file).
    private static final String SEED_FILE = "seed/games.json";

    // The release 2 games, in their old order, so their ids and demo cases stay the same.
    private static final List<String> FIRST_TWELVE = List.of(
            "Lantern Moth Puzzleworks", "Velocity Pebble Rally", "Clockwork Greenhouse",
            "Quiet Harbor Lights", "Ember Wastes Run", "Iron Tideline Tactics",
            "Pitchside Legends 2049", "Frostline Siege Works", "Starfall Cartographers",
            "Hollow Crown of Vael", "Rune Ledger Tactics", "Nebula Courier");

    // The eleven genres named in idea.md "Behavior".
    private static final Set<String> ELEVEN_GENRES = Set.of(
            "Action", "Adventure", "RPG", "Strategy", "Puzzle", "Sports",
            "Racing", "Horror", "Simulation", "Platformer", "Shooter");

    // The entries of the file, read once before each test.
    private List<JsonNode> entries;

    /**
     * Reads {@code seed/games.json} from the class path into a list of JSON objects.
     *
     * @throws IOException if the file cannot be read
     */
    // @BeforeEach: runs before every test.
    @BeforeEach
    void readSeedFile() throws IOException {
        // The class loader finds files under src/main/resources, as Spring's "classpath:" does.
        InputStream input = SeedFileTest.class.getClassLoader().getResourceAsStream(SEED_FILE);
        assertNotNull(input, SEED_FILE + " is not on the class path (src/main/resources/" + SEED_FILE + ")");
        try (input) {
            JsonNode root = new ObjectMapper().readTree(input);
            assertTrue(root.isArray(), SEED_FILE + " must be a JSON array of games");
            entries = new ArrayList<>();
            for (JsonNode entry : root) {
                entries.add(entry);
            }
        }
    }

    /**
     * Rule AC-2: the catalog has 100 games.
     * Sends: nothing; reads seed/games.json.
     * Expects: exactly 100 entries.
     */
    @Test
    void file_hasOneHundredEntries() {
        assertEquals(100, entries.size());
    }

    /**
     * Rule AC-2: every slug is used once, so each game page has its own address.
     * Sends: nothing; reads every entry's slug.
     * Expects: no slug is blank and none appears twice.
     */
    @Test
    void slugs_areUnique() {
        Set<String> seen = new HashSet<>();
        for (JsonNode entry : entries) {
            String slug = entry.path("slug").asString("");
            assertTrue(!slug.isBlank(), "an entry has no slug: " + entry.path("title").asString(""));
            assertTrue(seen.add(slug), "duplicate slug: " + slug);
        }
    }

    /**
     * Rule AC-2: the first 12 entries are the release 2 games in their old order, so their ids and
     * demo cases are unchanged.
     * Sends: nothing; reads the titles of entries 1 to 12.
     * Expects: Lantern Moth Puzzleworks ... Nebula Courier, in that order.
     */
    @Test
    void firstTwelveTitles_areTheReleaseTwoGamesInOrder() {
        List<String> firstTitles = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            firstTitles.add(entries.get(i).path("title").asString(""));
        }

        assertEquals(FIRST_TWELVE, firstTitles);
    }

    /**
     * Rule AC-2: the games use exactly the eleven genres of idea.md.
     * Sends: nothing; collects every genre name of every entry.
     * Expects: the set of distinct names equals the eleven names.
     */
    @Test
    void genres_areExactlyTheEleven() {
        Set<String> genres = new LinkedHashSet<>();
        for (JsonNode entry : entries) {
            for (JsonNode genre : entry.path("genres")) {
                genres.add(genre.asString(""));
            }
        }

        assertEquals(11, genres.size(), "distinct genres: " + genres);
        assertEquals(ELEVEN_GENRES, genres);
    }

    /**
     * Rule AC-2 (the seeder's validation, spec.md "Validation"): every entry would be accepted at
     * start-up.
     * Sends: nothing; reads each entry's tierRank, status and tierChange.
     * Expects: tierRank is 1, 2 or 3; status is a GameStatus name; a tierChange, when present, also
     * names tier 1 to 3.
     */
    @Test
    void everyEntry_passesTheSeedersValidation() {
        Set<String> statusNames = new HashSet<>();
        for (GameStatus status : GameStatus.values()) {
            statusNames.add(status.name());
        }

        int position = 0;
        for (JsonNode entry : entries) {
            position++;
            String label = "entry " + position + " (" + entry.path("title").asString("") + ")";
            int tierRank = entry.path("tierRank").asInt(0);
            assertTrue(tierRank >= 1 && tierRank <= 3, label + " has tierRank " + tierRank);
            String status = entry.path("status").asString("");
            assertTrue(statusNames.contains(status), label + " has unknown status " + status);
            JsonNode tierChange = entry.path("tierChange");
            if (!tierChange.isMissingNode() && !tierChange.isNull()) {
                int newRank = tierChange.path("tierRank").asInt(0);
                assertTrue(newRank >= 1 && newRank <= 3, label + " has tierChange.tierRank " + newRank);
            }
        }
    }
}
