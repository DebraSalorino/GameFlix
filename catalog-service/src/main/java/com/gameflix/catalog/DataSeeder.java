package com.gameflix.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fills an empty catalog from the data file {@code seed/games.json} at startup: 100 games in 11
 * genres (run 31, D-115).
 *
 * <p>Where it sits: Spring runs it once after startup. It writes through {@link GenreRepository}
 * and {@link GameRepository}; no controller is involved. It does nothing when games already exist,
 * so an existing database keeps its games until {@code scripts/demo-reset.sh} recreates it.
 *
 * <p>Satisfies docs/SPEC.md section 6, "Seed data", and section 4 ("one DataSeeder class per
 * service ... that does nothing when the tables already hold rows"), M-07. Changing the catalog
 * is an edit of the data file, not of this class. The first 12 entries are the release 2 games in
 * their old order, so their ids and demo cases stay the same ("Ember Wastes Run" leaves in 7 days,
 * "Nebula Courier" starts in 30, "Frostline Siege Works" is DRAFT, "Clockwork Greenhouse" is US
 * only, "Hollow Crown of Vael" moves to tier 2 in 10 days). Titles and studios are invented.
 *
 * <p>Every entry is checked before anything is saved: a wrong tier, an unknown status or a
 * repeated slug stops startup with a message naming the entry, instead of seeding half a catalog.
 */
// @Component: Spring creates one instance; as an ApplicationRunner its run() is called at startup.
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    // The data file, inside the service's JAR (src/main/resources/seed/games.json).
    private static final String SEED_FILE = "seed/games.json";

    // When every seeded game's first tier takes effect: long before any demo (SPEC-R2 6.1).
    private static final Instant SCHEDULE_START = Instant.parse("2000-01-01T00:00:00Z");

    private final GameRepository gameRepository;
    private final GenreRepository genreRepository;
    private final Clock clock;
    private final Resource seedFile;

    /**
     * The constructor Spring uses: the data file from the classpath.
     *
     * @param gameRepository  writes games
     * @param genreRepository writes genres
     * @param clock           the moment of startup, which the license dates are measured from
     */
    // @Autowired: with two constructors, this tells Spring which one to call.
    @Autowired
    public DataSeeder(GameRepository gameRepository, GenreRepository genreRepository, Clock clock) {
        this(gameRepository, genreRepository, clock, new ClassPathResource(SEED_FILE));
    }

    /**
     * The constructor tests use, to seed from a small file of their own.
     *
     * @param gameRepository  writes games
     * @param genreRepository writes genres
     * @param clock           the moment of startup
     * @param seedFile        the JSON file to read
     */
    DataSeeder(GameRepository gameRepository, GenreRepository genreRepository, Clock clock, Resource seedFile) {
        this.gameRepository = gameRepository;
        this.genreRepository = genreRepository;
        this.clock = clock;
        this.seedFile = seedFile;
    }

    /**
     * One entry of {@code games.json}. Jackson fills a record by matching the JSON names to the
     * component names (a name the record does not have is ignored). The two offsets are days from
     * the first startup (negative is in the past).
     *
     * @param title                  the display title
     * @param slug                   the URL name, unique, e.g. "ember-wastes-run"
     * @param shortDescription       one line for the catalog
     * @param longDescription        the game page's text
     * @param publisher              the publisher's name
     * @param developer              the studio's name
     * @param releaseDate            the release date, "yyyy-mm-dd"
     * @param genres                 genre names; at least one
     * @param tierRank               the tier now: 1 Essential, 2 Premium, 3 Ultimate
     * @param status                 DRAFT, PUBLISHED or ARCHIVED
     * @param permittedRegions       region codes; at least one
     * @param licenseStartOffsetDays days from the first start until the license starts
     * @param licenseEndOffsetDays   days from the first start until the license ends
     * @param tierChange             a scheduled tier change, or null
     * @param coverImage             the cover's address, e.g. "/covers/ember-wastes-run.jpg"
     * @param demoNote               a note for people reading the file; the seeder ignores it
     */
    record SeedGame(String title, String slug, String shortDescription, String longDescription,
                    String publisher, String developer, LocalDate releaseDate, List<String> genres,
                    int tierRank, String status, List<String> permittedRegions,
                    int licenseStartOffsetDays, int licenseEndOffsetDays, SeedTierChange tierChange,
                    String coverImage, String demoNote) {
    }

    /**
     * A scheduled tier change in the data file: the game moves to {@code tierRank} {@code inDays}
     * days after the first startup.
     *
     * @param tierRank the new tier, 1 to 3
     * @param inDays   days from the first start
     */
    record SeedTierChange(int tierRank, int inDays) {
    }

    /**
     * Inserts the genres and games from the data file, unless the catalog already holds games.
     *
     * @param args the command-line arguments (not used)
     */
    // @Transactional: the genres and games are saved together or not at all, so a failure while
    // saving can never leave genres behind that would stop the next start (review, run 31).
    @Transactional
    @Override
    public void run(ApplicationArguments args) {
        // Do nothing on later starts, so restarting never duplicates or resets data.
        if (gameRepository.count() > 0) {
            return;
        }

        List<SeedGame> entries = readSeedFile();
        validate(entries);

        // One genre per distinct name, in the order the file first names them. A LinkedHashMap
        // keeps that order and lets each game look its genres up by name.
        Map<String, Genre> genres = new LinkedHashMap<>();
        for (SeedGame entry : entries) {
            for (String name : entry.genres()) {
                if (!genres.containsKey(name)) {
                    genres.put(name, genreRepository.save(new Genre(name)));
                }
            }
        }

        // License dates are relative to the first startup, so "leaving soon" and "not yet
        // started" are true whenever the demo volume is created.
        Instant now = clock.instant();
        List<Game> games = new ArrayList<>();
        for (SeedGame entry : entries) {
            games.add(toGame(entry, genres, now));
        }

        gameRepository.saveAll(games);
        log.info("Seeded {} genres and {} games from {}.", genres.size(), games.size(), SEED_FILE);
    }

    /**
     * Reads the whole data file into a list of entries.
     *
     * @return the entries, in file order
     * @throws IllegalStateException if the file cannot be read or is not valid JSON for SeedGame
     */
    private List<SeedGame> readSeedFile() {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        // try-with-resources: the stream is closed even when reading fails.
        try (InputStream in = seedFile.getInputStream()) {
            SeedGame[] entries = jsonMapper.readValue(in, SeedGame[].class);
            return Arrays.asList(entries);
        } catch (IOException | JacksonException e) {
            throw new IllegalStateException("Cannot read the catalog seed file " + seedFile.getDescription()
                    + ": " + e.getMessage(), e);
        }
    }

    /**
     * Checks every entry before anything is saved (run 31): the required values are there, the
     * tier (and any scheduled tier) is 1 to 3, the status is known and no earlier entry used the
     * slug. The message names the entry by position and title.
     *
     * @param entries the entries from the file
     * @throws IllegalStateException on the first entry that breaks a rule
     */
    static void validate(List<SeedGame> entries) {
        Set<String> slugs = new HashSet<>();
        for (int i = 0; i < entries.size(); i++) {
            SeedGame entry = entries.get(i);
            // Position 1 is the first entry, as a person counts.
            String name = "games.json entry " + (i + 1) + " (\"" + entry.title() + "\")";
            if (isBlank(entry.title()) || isBlank(entry.slug()) || entry.releaseDate() == null) {
                throw new IllegalStateException(name + ": title, slug and releaseDate are required");
            }
            if (entry.genres() == null || entry.genres().isEmpty()) {
                throw new IllegalStateException(name + ": needs at least one genre");
            }
            if (entry.permittedRegions() == null || entry.permittedRegions().isEmpty()) {
                throw new IllegalStateException(name + ": needs at least one permitted region");
            }
            if (entry.tierRank() < 1 || entry.tierRank() > 3) {
                throw new IllegalStateException(name + ": tierRank must be 1, 2 or 3, not " + entry.tierRank());
            }
            if (!isKnownStatus(entry.status())) {
                throw new IllegalStateException(name + ": unknown status " + entry.status()
                        + " (use DRAFT, PUBLISHED or ARCHIVED)");
            }
            if (entry.tierChange() != null
                    && (entry.tierChange().tierRank() < 1 || entry.tierChange().tierRank() > 3)) {
                throw new IllegalStateException(name + ": tierChange.tierRank must be 1, 2 or 3, not "
                        + entry.tierChange().tierRank());
            }
            // Set.add returns false when the slug is already in the set.
            if (!slugs.add(entry.slug())) {
                throw new IllegalStateException(name + ": duplicate slug " + entry.slug());
            }
        }
    }

    /**
     * @param text a value from the file, possibly null
     * @return true if it is missing or only spaces
     */
    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    /**
     * @param status a status name from the file, possibly null
     * @return true if it is the name of a {@link GameStatus}
     */
    private static boolean isKnownStatus(String status) {
        for (GameStatus known : GameStatus.values()) {
            if (known.name().equals(status)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds one game from its entry.
     *
     * @param entry  the entry from the file
     * @param genres the saved genres by name
     * @param now    the moment of the first startup
     * @return a new, not-yet-saved game
     */
    private Game toGame(SeedGame entry, Map<String, Genre> genres, Instant now) {
        Set<Genre> gameGenres = new HashSet<>();
        for (String name : entry.genres()) {
            gameGenres.add(genres.get(name));
        }
        Instant licenseStart = now.plus(Duration.ofDays(entry.licenseStartOffsetDays()));
        Instant licenseEnd = now.plus(Duration.ofDays(entry.licenseEndOffsetDays()));

        // new HashSet: the entity needs sets it can change.
        Game game = new Game(entry.title(), entry.slug(), entry.shortDescription(), entry.longDescription(),
                entry.publisher(), entry.developer(), entry.releaseDate(), entry.coverImage(),
                GameStatus.valueOf(entry.status()), licenseStart, licenseEnd,
                gameGenres, new HashSet<>(entry.permittedRegions()));

        // The game's tier, in effect since 2000-01-01 (docs/SPEC-R2.md section 6.1).
        game.addTierEntry(entry.tierRank(), SCHEDULE_START, now);

        // A scheduled change (SPEC-R2 section 10): at midnight UTC, so the date the page shows is
        // the moment it happens.
        SeedTierChange change = entry.tierChange();
        if (change != null) {
            Instant effectiveFrom = now.plus(Duration.ofDays(change.inDays())).truncatedTo(ChronoUnit.DAYS);
            game.addTierEntry(change.tierRank(), effectiveFrom, now);
        }
        return game;
    }
}
