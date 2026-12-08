package com.gameflix.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests the catalog seed's tier schedule (run 11 review: the flow check alone cannot tell a broken
 * seed from a change that has already happened), and seeding from a data file (run 31-catalog-data,
 * spec.md AC-3: a small fixture is seeded field by field, nothing is read when games exist, and a
 * bad entry stops start-up before anything is saved).
 */
// @ExtendWith(MockitoExtension): creates the @Mock fields before each test.
@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    /** The first start of the demo volume, in the middle of a day. */
    private static final Instant FIRST_START = Instant.parse("2026-12-07T18:47:24Z");

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GenreRepository genreRepository;

    /**
     * Rule (SPEC-R2 section 10, D-91): every seeded game has a tier in effect, and Hollow Crown of
     * Vael is tier 3 now with a move to tier 2 at midnight UTC ten days after the first start.
     * Sends: run() on an empty catalog at 2026-12-07T18:47:24Z.
     * Expects: every saved game has a current tier; Hollow Crown is tier 3 with an upcoming change
     * (2, 2026-12-17T00:00:00Z); Starfall Cartographers is tier 3 with no upcoming change.
     */
    @Test
    @SuppressWarnings("unchecked")
    void seed_givesEveryGameATier_andHollowCrownAFutureMove() {
        when(gameRepository.count()).thenReturn(0L);
        when(genreRepository.save(any(Genre.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);
        new DataSeeder(gameRepository, genreRepository, clock).run(null);

        ArgumentCaptor<List<Game>> saved = ArgumentCaptor.forClass(List.class);
        verify(gameRepository).saveAll(saved.capture());
        GameService rules = new GameService(gameRepository, genreRepository, clock);

        for (Game game : saved.getValue()) {
            assertNotNull(rules.currentTierRank(game, FIRST_START), game.getTitle() + " has no tier");
            if (game.getTitle().equals("Hollow Crown of Vael")) {
                assertEquals(Integer.valueOf(3), rules.currentTierRank(game, FIRST_START));
                assertEquals(2, rules.upcomingTierChange(game, FIRST_START).tierRank());
                assertEquals(Instant.parse("2026-12-17T00:00:00Z"),
                        rules.upcomingTierChange(game, FIRST_START).effectiveFrom());
            }
            if (game.getTitle().equals("Starfall Cartographers")) {
                assertEquals(Integer.valueOf(3), rules.currentTierRank(game, FIRST_START));
                assertNull(rules.upcomingTierChange(game, FIRST_START));
            }
        }
    }

    // ------------------------------------------------------------------ data file (run 31)

    /**
     * A three-entry data file in the shape of seed/games.json. Alpha Quest has a tier change and
     * EU/UK only; Beta Run is a DRAFT that starts in 30 days; Gamma Cup is ARCHIVED. The genres
     * first appear in the order RPG, Action, Horror, Sports.
     */
    private static final String FIXTURE = """
            [
              {"title": "Alpha Quest", "slug": "alpha-quest",
               "shortDescription": "Alpha short.", "longDescription": "Alpha long.",
               "publisher": "First Light Publishing", "developer": "Alpha Dev",
               "releaseDate": "2026-01-10", "genres": ["RPG", "Action"], "tierRank": 3,
               "status": "PUBLISHED", "permittedRegions": ["EU", "UK"],
               "licenseStartOffsetDays": -10, "licenseEndOffsetDays": 20,
               "tierChange": {"tierRank": 2, "inDays": 5},
               "coverImage": "/covers/alpha-quest.jpg", "demoNote": "Drops to tier 2 in 5 days"},
              {"title": "Beta Run", "slug": "beta-run",
               "shortDescription": "Beta short.", "longDescription": "Beta long.",
               "publisher": "Second Wind Publishing", "developer": "Beta Dev",
               "releaseDate": "2025-06-01", "genres": ["Action", "Horror"], "tierRank": 1,
               "status": "DRAFT", "permittedRegions": ["US"],
               "licenseStartOffsetDays": 30, "licenseEndOffsetDays": 400,
               "tierChange": null,
               "coverImage": "/covers/beta-run.jpg", "demoNote": ""},
              {"title": "Gamma Cup", "slug": "gamma-cup",
               "shortDescription": "Gamma short.", "longDescription": "Gamma long.",
               "publisher": "Third Rail Publishing", "developer": "Gamma Dev",
               "releaseDate": "2024-02-29", "genres": ["Sports"], "tierRank": 2,
               "status": "ARCHIVED", "permittedRegions": ["US", "EU", "UK"],
               "licenseStartOffsetDays": -365, "licenseEndOffsetDays": 1095,
               "tierChange": null,
               "coverImage": "/covers/gamma-cup.jpg", "demoNote": ""}
            ]
            """;

    /**
     * Rule AC-3 (spec.md "Contract", Seeder): an empty catalog is filled from the data file: one
     * genre per distinct name in order of first appearance, then the games in file order with
     * every field copied and the licence dates measured from start-up.
     * Sends: run() with count() = 0, the three-entry fixture and a clock fixed at
     * 2026-12-07T18:47:24Z.
     * Expects: genres saved RPG, Action, Horror, Sports; games saved Alpha Quest, Beta Run, Gamma
     * Cup; Alpha Quest has its slug, descriptions, publisher, developer, release date, cover,
     * PUBLISHED, regions EU and UK, genres Action and RPG, licence from 10 days before to 20 days
     * after start-up; Beta Run is DRAFT, US only, from 30 to 400 days after; Gamma Cup is ARCHIVED
     * with its own publisher.
     */
    @Test
    void seedFromFile_savesGenresAndGamesInFileOrder() {
        when(gameRepository.count()).thenReturn(0L);
        when(genreRepository.save(any(Genre.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);

        new DataSeeder(gameRepository, genreRepository, clock, resource(FIXTURE)).run(null);

        // The genres, in the order they were saved.
        ArgumentCaptor<Genre> savedGenres = ArgumentCaptor.forClass(Genre.class);
        verify(genreRepository, times(4)).save(savedGenres.capture());
        List<String> genreNames = new ArrayList<>();
        for (Genre genre : savedGenres.getAllValues()) {
            genreNames.add(genre.getName());
        }
        assertEquals(List.of("RPG", "Action", "Horror", "Sports"), genreNames);

        List<Game> games = savedGames();
        assertEquals(3, games.size());
        assertEquals("Alpha Quest", games.get(0).getTitle());
        assertEquals("Beta Run", games.get(1).getTitle());
        assertEquals("Gamma Cup", games.get(2).getTitle());

        Game alpha = games.get(0);
        assertEquals("alpha-quest", alpha.getSlug());
        assertEquals("Alpha short.", alpha.getShortDescription());
        assertEquals("Alpha long.", alpha.getLongDescription());
        assertEquals("First Light Publishing", alpha.getPublisher());
        assertEquals("Alpha Dev", alpha.getDeveloper());
        assertEquals(LocalDate.of(2026, 1, 10), alpha.getReleaseDate());
        assertEquals("/covers/alpha-quest.jpg", alpha.getCoverImage());
        assertEquals(GameStatus.PUBLISHED, alpha.getStatus());
        assertEquals(Set.of("EU", "UK"), alpha.getPermittedRegions());
        assertEquals(List.of("Action", "RPG"), sortedGenreNames(alpha));
        assertEquals(FIRST_START.minus(Duration.ofDays(10)), alpha.getLicenseStart());
        assertEquals(FIRST_START.plus(Duration.ofDays(20)), alpha.getLicenseEnd());

        Game beta = games.get(1);
        assertEquals(GameStatus.DRAFT, beta.getStatus());
        assertEquals(Set.of("US"), beta.getPermittedRegions());
        assertEquals("Second Wind Publishing", beta.getPublisher());
        assertEquals(List.of("Action", "Horror"), sortedGenreNames(beta));
        assertEquals(FIRST_START.plus(Duration.ofDays(30)), beta.getLicenseStart());
        assertEquals(FIRST_START.plus(Duration.ofDays(400)), beta.getLicenseEnd());

        Game gamma = games.get(2);
        assertEquals(GameStatus.ARCHIVED, gamma.getStatus());
        assertEquals("Third Rail Publishing", gamma.getPublisher());
        assertEquals(Set.of("US", "EU", "UK"), gamma.getPermittedRegions());
    }

    /**
     * Rule AC-3 (spec.md "Contract", Seeder): each game gets its tier from 2000-01-01, and a
     * tierChange becomes a second entry at midnight UTC "inDays" days after start-up.
     * Sends: run() with count() = 0 and the fixture, at 2026-12-07T18:47:24Z.
     * Expects: Alpha Quest is tier 3 now with an upcoming change (2, 2026-12-12T00:00:00Z); Gamma
     * Cup is tier 2 with no upcoming change.
     */
    @Test
    void seedFromFile_givesTiersAndTheTierChange() {
        when(gameRepository.count()).thenReturn(0L);
        when(genreRepository.save(any(Genre.class))).thenAnswer(invocation -> invocation.getArgument(0));
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);

        new DataSeeder(gameRepository, genreRepository, clock, resource(FIXTURE)).run(null);

        List<Game> games = savedGames();
        GameService rules = new GameService(gameRepository, genreRepository, clock);
        Game alpha = games.get(0);
        assertEquals(Integer.valueOf(3), rules.currentTierRank(alpha, FIRST_START));
        assertNotNull(rules.upcomingTierChange(alpha, FIRST_START), "Alpha Quest has no tier change");
        assertEquals(2, rules.upcomingTierChange(alpha, FIRST_START).tierRank());
        assertEquals(Instant.parse("2026-12-12T00:00:00Z"), rules.upcomingTierChange(alpha, FIRST_START).effectiveFrom());

        Game gamma = games.get(2);
        assertEquals(Integer.valueOf(2), rules.currentTierRank(gamma, FIRST_START));
        assertNull(rules.upcomingTierChange(gamma, FIRST_START));
    }

    /**
     * Rule AC-3 (spec.md "Contract", Seeder): when games already exist the seeder does nothing and
     * does not even read the file, so a restart never duplicates or resets data.
     * Sends: run() with count() = 1 and a file that throws as soon as it is opened.
     * Expects: no exception; no genre and no game saved.
     */
    @Test
    void seedFromFile_gamesExist_readsAndSavesNothing() {
        when(gameRepository.count()).thenReturn(1L);
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);
        Resource unreadable = new AbstractResource() {
            @Override
            public String getDescription() {
                return "a file that must not be opened";
            }

            @Override
            public InputStream getInputStream() throws IOException {
                throw new IOException("the seeder opened the data file although games exist");
            }
        };

        assertDoesNotThrow(() -> new DataSeeder(gameRepository, genreRepository, clock, unreadable).run(null));

        verify(genreRepository, never()).save(any(Genre.class));
        verify(gameRepository, never()).saveAll(any());
    }

    /**
     * Rule AC-3 (spec.md "Validation"): a tier outside 1 to 3 stops start-up, naming the entry.
     * Sends: run() on an empty catalog with a file whose third entry, "Gamma Cup", has tierRank 4.
     * Expects: IllegalStateException whose message names "Gamma Cup" and position 3; nothing saved.
     */
    @Test
    void seedFromFile_tierFour_stopsNamingTheEntry() {
        String json = "[" + entry("Alpha Quest", "alpha-quest", 1, "PUBLISHED") + ","
                + entry("Beta Run", "beta-run", 2, "PUBLISHED") + ","
                + entry("Gamma Cup", "gamma-cup", 4, "PUBLISHED") + "]";

        assertStopsNaming(json, "Gamma Cup", 3);
    }

    /**
     * Rule AC-3 (spec.md "Validation"): a status that is not a GameStatus name stops start-up.
     * Sends: run() on an empty catalog with a file whose second entry, "Beta Run", has status "LIVE".
     * Expects: IllegalStateException whose message names "Beta Run" and position 2; nothing saved.
     */
    @Test
    void seedFromFile_unknownStatus_stopsNamingTheEntry() {
        String json = "[" + entry("Alpha Quest", "alpha-quest", 1, "PUBLISHED") + ","
                + entry("Beta Run", "beta-run", 1, "LIVE") + ","
                + entry("Gamma Cup", "gamma-cup", 3, "PUBLISHED") + "]";

        assertStopsNaming(json, "Beta Run", 2);
    }

    /**
     * Rule AC-3 (spec.md "Validation"): a slug already used by an earlier entry stops start-up,
     * and the message says "duplicate slug".
     * Sends: run() on an empty catalog with a file whose third entry, "Gamma Cup", reuses the slug
     * "alpha-quest".
     * Expects: IllegalStateException whose message names "Gamma Cup", position 3 and "duplicate
     * slug"; nothing saved.
     */
    @Test
    void seedFromFile_duplicateSlug_stopsNamingTheEntry() {
        String json = "[" + entry("Alpha Quest", "alpha-quest", 1, "PUBLISHED") + ","
                + entry("Beta Run", "beta-run", 2, "PUBLISHED") + ","
                + entry("Gamma Cup", "alpha-quest", 3, "PUBLISHED") + "]";

        IllegalStateException error = assertStopsNaming(json, "Gamma Cup", 3);

        assertTrue(error.getMessage().contains("duplicate slug"), "message: " + error.getMessage());
    }

    /**
     * Rule (review, run 31): an entry with no genres stops start-up before anything is saved,
     * naming the entry, instead of failing later with a NullPointerException.
     * Sends: run() on an empty catalog; the second entry, "Beta Run", has "genres": [].
     * Expects: IllegalStateException naming "Beta Run" and position 2; nothing saved.
     */
    @Test
    void seedFromFile_noGenres_stopsNamingTheEntry() {
        String json = "[" + entry("Alpha Quest", "alpha-quest", 1, "PUBLISHED") + ","
                + entry("Beta Run", "beta-run", 2, "PUBLISHED").replace("\"genres\": [\"Action\"]", "\"genres\": []")
                + "]";

        assertStopsNaming(json, "Beta Run", 2);
    }

    /**
     * Rule (review, run 31): a scheduled tier change to a tier outside 1 to 3 stops start-up
     * before anything is saved, naming the entry.
     * Sends: run() on an empty catalog; the first entry, "Alpha Quest", has tierChange tierRank 5.
     * Expects: IllegalStateException naming "Alpha Quest" and position 1; nothing saved.
     */
    @Test
    void seedFromFile_tierChangeToTierFive_stopsNamingTheEntry() {
        String json = "[" + entry("Alpha Quest", "alpha-quest", 1, "PUBLISHED")
                .replace("\"tierChange\": null", "\"tierChange\": {\"tierRank\": 5, \"inDays\": 3}") + "]";

        assertStopsNaming(json, "Alpha Quest", 1);
    }

    /**
     * Rule (spec.md "Validation"): a file that is not valid JSON also stops start-up before
     * anything is saved.
     * Sends: run() on an empty catalog with the text "[{ not json".
     * Expects: IllegalStateException; no genre and no game saved.
     */
    @Test
    void seedFromFile_unparseableFile_stops() {
        when(gameRepository.count()).thenReturn(0L);
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);
        DataSeeder seeder = new DataSeeder(gameRepository, genreRepository, clock, resource("[{ not json"));

        assertThrows(IllegalStateException.class, () -> seeder.run(null));

        verify(genreRepository, never()).save(any(Genre.class));
        verify(gameRepository, never()).saveAll(any());
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Runs the seeder on an empty catalog with the given file and checks that it stops before
     * saving anything, with a message naming the entry.
     *
     * @param json     the data file's text
     * @param title    the title the message must name
     * @param position the 1-based position the message must name
     * @return the exception, for further checks
     */
    private IllegalStateException assertStopsNaming(String json, String title, int position) {
        when(gameRepository.count()).thenReturn(0L);
        Clock clock = Clock.fixed(FIRST_START, ZoneOffset.UTC);
        DataSeeder seeder = new DataSeeder(gameRepository, genreRepository, clock, resource(json));

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> seeder.run(null));

        String message = error.getMessage();
        assertNotNull(message, "the exception has no message");
        assertTrue(message.contains(title), "message does not name the title: " + message);
        assertTrue(message.contains(String.valueOf(position)), "message does not name position " + position + ": " + message);
        // Validation comes first, so nothing at all reaches the database.
        verify(genreRepository, never()).save(any(Genre.class));
        verify(gameRepository, never()).saveAll(any());
        return error;
    }

    /**
     * Builds one valid data-file entry, apart from the values given.
     *
     * @return the entry as JSON text
     */
    private static String entry(String title, String slug, int tierRank, String status) {
        return """
                {"title": "%s", "slug": "%s", "shortDescription": "Short.", "longDescription": "Long.",
                 "publisher": "Publisher", "developer": "Developer", "releaseDate": "2026-01-01",
                 "genres": ["Action"], "tierRank": %d, "status": "%s", "permittedRegions": ["US"],
                 "licenseStartOffsetDays": -365, "licenseEndOffsetDays": 1095, "tierChange": null,
                 "coverImage": "/covers/%s.jpg", "demoNote": ""}
                """.formatted(title, slug, tierRank, status, slug);
    }

    /**
     * Wraps JSON text as a Spring Resource, the way the seeder receives its data file.
     *
     * @param json the file's text
     * @return a resource that reads that text as UTF-8
     */
    private static Resource resource(String json) {
        return new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Captures the one list the seeder handed to gameRepository.saveAll.
     *
     * @return the saved games, in the order they were given
     */
    @SuppressWarnings("unchecked")
    private List<Game> savedGames() {
        ArgumentCaptor<List<Game>> saved = ArgumentCaptor.forClass(List.class);
        verify(gameRepository).saveAll(saved.capture());
        return saved.getValue();
    }

    /**
     * @param game a game
     * @return its genre names, A to Z (a Set has no order)
     */
    private static List<String> sortedGenreNames(Game game) {
        List<String> names = new ArrayList<>();
        for (Genre genre : game.getGenres()) {
            names.add(genre.getName());
        }
        Collections.sort(names);
        return names;
    }
}
